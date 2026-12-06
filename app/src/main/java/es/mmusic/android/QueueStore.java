package es.mmusic.android;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.List;

final class QueueStore {
    // At most three bytes per character in modified UTF-8, so a clipped name always fits writeUTF.
    private static final int TEXT_LIMIT = 16_000;

    static String clip(String value, int limit) {
        if (value.length() <= limit) return value;
        int end = Character.isHighSurrogate(value.charAt(limit - 1)) ? limit - 1 : limit;
        return value.substring(0, end);
    }

    private static final int QUEUE_FORMAT = 5;
    private static final int CURSOR_FORMAT = 2;
    static final int MAX_TRACKS = 100_000;
    private final Path queueFile;
    private final Path cursorFile;

    /** {@code seconds} is the song's length, 0 when unknown (queues and histories saved before it was kept). */
    record Track(String id, String title, String artist, String album, String cover, String albumId, String artistId,
                 int seconds) {
        Track(String id, String title, String artist, String album, String cover, String albumId, String artistId) {
            this(id, title, artist, album, cover, albumId, artistId, 0);
        }
    }

    record Cursor(String revision, int index, long position, boolean shuffled, boolean ended,
                  long listened, long startedAt, boolean reported, int repeatMode) {}

    record Queue(String account, List<Track> tracks, int[] shuffleOrder, Cursor cursor) {}

    QueueStore(Path directory) {
        queueFile = directory.resolve("queue.bin");
        cursorFile = directory.resolve("queue-position.bin");
    }

    boolean hasSavedQueue(String account) {
        try (DataInputStream input = input(queueFile)) {
            int format = readHeader(input, account);
            if (format == 0) return false;
            readCursor(input, format >= 3);
            int size = input.readInt();
            return size > 0 && size <= MAX_TRACKS;
        } catch (IOException ignored) {
            return false;
        }
    }

    Queue load(String account) throws IOException {
        try (DataInputStream input = input(queueFile)) {
            int format = readHeader(input, account);
            if (format == 0) return null;
            Cursor initial = readCursor(input, format >= 3);
            int size = input.readInt();
            if (size <= 0 || size > MAX_TRACKS) throw new IOException("Invalid queue size");
            ArrayList<Track> tracks = new ArrayList<>(size);
            for (int i = 0; i < size; i++) {
                String id = input.readUTF();
                if (id.isEmpty()) throw new IOException("Invalid track");
                tracks.add(new Track(id, input.readUTF(), input.readUTF(), input.readUTF(),
                        format >= 2 ? input.readUTF() : "", format >= 4 ? input.readUTF() : "",
                        format >= 4 ? input.readUTF() : "", format >= 5 ? Math.max(0, input.readInt()) : 0));
            }
            int[] shuffleOrder = new int[size];
            boolean[] seen = new boolean[size];
            for (int i = 0; i < size; i++) {
                int index = input.readInt();
                if (index < 0 || index >= size || seen[index]) throw new IOException("Invalid shuffle order");
                seen[index] = true;
                shuffleOrder[i] = index;
            }
            Cursor latest = loadCursor();
            Cursor position = valid(latest, initial.revision, size) ? latest : initial;
            if (!valid(position, initial.revision, size)) throw new IOException("Invalid playback position");
            return new Queue(account, tracks, shuffleOrder, position);
        } catch (NoSuchFileException absent) {
            return null;
        }
    }

    private static int readHeader(DataInputStream input, String account) throws IOException {
        int format = input.readInt();
        return format >= 1 && format <= QUEUE_FORMAT && account.equals(input.readUTF()) ? format : 0;
    }

    private Cursor loadCursor() {
        try (DataInputStream input = input(cursorFile)) {
            int format = input.readInt();
            return format >= 1 && format <= CURSOR_FORMAT ? readCursor(input, format >= 2) : null;
        } catch (IOException ignored) {
            return null;
        }
    }

    void save(Queue queue) throws IOException {
        int size = queue.tracks.size();
        if (size <= 0 || size > MAX_TRACKS || queue.shuffleOrder.length != size) {
            clear();
            return;
        }
        write(queueFile, output -> {
            output.writeInt(QUEUE_FORMAT);
            output.writeUTF(queue.account);
            writeCursor(output, queue.cursor);
            output.writeInt(size);
            for (Track track : queue.tracks) {
                output.writeUTF(track.id);
                // writeUTF refuses more than 64 KB, which would keep an older queue on disk; shorten long names.
                output.writeUTF(clip(track.title, TEXT_LIMIT));
                output.writeUTF(clip(track.artist, TEXT_LIMIT));
                output.writeUTF(clip(track.album, TEXT_LIMIT));
                output.writeUTF(track.cover);
                output.writeUTF(track.albumId);
                output.writeUTF(track.artistId);
                output.writeInt(track.seconds);
            }
            for (int index : queue.shuffleOrder) output.writeInt(index);
        });
    }

    void saveCursor(Cursor cursor) throws IOException {
        write(cursorFile, output -> {
            output.writeInt(CURSOR_FORMAT);
            writeCursor(output, cursor);
        });
    }

    void clear() throws IOException {
        Files.deleteIfExists(queueFile);
        Files.deleteIfExists(cursorFile);
    }

    private static boolean valid(Cursor cursor, String revision, int size) {
        return cursor != null && revision.equals(cursor.revision) && cursor.index >= 0
                && cursor.index < size && cursor.position >= 0 && cursor.listened >= 0
                && cursor.repeatMode >= 0 && cursor.repeatMode <= 2;
    }

    private static Cursor readCursor(DataInputStream input, boolean hasRepeatMode) throws IOException {
        return new Cursor(input.readUTF(), input.readInt(), input.readLong(), input.readBoolean(),
                input.readBoolean(), input.readLong(), input.readLong(), input.readBoolean(),
                hasRepeatMode ? input.readInt() : 0);
    }

    private static void writeCursor(DataOutputStream output, Cursor cursor) throws IOException {
        output.writeUTF(cursor.revision);
        output.writeInt(cursor.index);
        output.writeLong(cursor.position);
        output.writeBoolean(cursor.shuffled);
        output.writeBoolean(cursor.ended);
        output.writeLong(cursor.listened);
        output.writeLong(cursor.startedAt);
        output.writeBoolean(cursor.reported);
        output.writeInt(cursor.repeatMode);
    }

    private static DataInputStream input(Path path) throws IOException {
        return new DataInputStream(new BufferedInputStream(Files.newInputStream(path)));
    }

    private static void write(Path path, WriteAction action) throws IOException {
        Path pending = path.resolveSibling(path.getFileName() + ".new");
        try {
            try (DataOutputStream output = new DataOutputStream(new BufferedOutputStream(Files.newOutputStream(pending)))) {
                action.write(output);
            }
            Files.move(pending, path, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
        } finally {
            Files.deleteIfExists(pending);
        }
    }

    private interface WriteAction {
        void write(DataOutputStream output) throws IOException;
    }
}
