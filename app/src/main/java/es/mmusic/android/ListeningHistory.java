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
import java.util.Collections;
import java.util.List;

final class ListeningHistory {
    private static final int FORMAT = 3;
    private static final int LIMIT = 50;
    private static final int FIELD_LIMIT = 512;
    private final Path directory;

    ListeningHistory(Path directory) {
        this.directory = directory;
    }

    List<QueueStore.Track> load(String account) throws IOException {
        try (DataInputStream input = new DataInputStream(new BufferedInputStream(Files.newInputStream(file(account))))) {
            int format = input.readInt();
            if (format < 1 || format > FORMAT) throw new IOException("Unknown history format");
            int count = input.readInt();
            if (count < 0 || count > LIMIT) throw new IOException("Invalid history count");
            ArrayList<QueueStore.Track> tracks = new ArrayList<>(count);
            for (int i = 0; i < count; i++) {
                String id = readField(input);
                if (id.isEmpty()) throw new IOException("Invalid track ID");
                tracks.add(new QueueStore.Track(id, readField(input), readField(input), readField(input), readField(input),
                        format >= 2 ? readField(input) : "", format >= 2 ? readField(input) : "",
                        format >= 3 ? Math.max(0, input.readInt()) : 0));
            }
            return tracks;
        } catch (NoSuchFileException absent) {
            return Collections.emptyList();
        }
    }

    void record(String account, QueueStore.Track track) throws IOException {
        List<QueueStore.Track> previous;
        try {
            previous = load(account);
        } catch (IOException damaged) {
            previous = Collections.emptyList();
        }
        // A replay of the current head does not change the stored list.
        if (!previous.isEmpty() && previous.get(0).equals(track)) return;
        ArrayList<QueueStore.Track> updated = new ArrayList<>(LIMIT);
        updated.add(track);
        for (QueueStore.Track older : previous) {
            if (updated.size() == LIMIT) break;
            if (!older.id().equals(track.id())) updated.add(older);
        }
        write(file(account), updated);
    }

    private Path file(String account) {
        // Account identities are SHA-256 digests of the server URL and username.
        if (!account.matches("[0-9a-f]{64}")) throw new IllegalArgumentException("Invalid account identity");
        return directory.resolve("listening-" + account + ".bin");
    }

    private void write(Path destination, List<QueueStore.Track> tracks) throws IOException {
        Path pending = Files.createTempFile(directory, "listening", ".new");
        try {
            try (DataOutputStream output = new DataOutputStream(new BufferedOutputStream(Files.newOutputStream(pending)))) {
                output.writeInt(FORMAT);
                output.writeInt(tracks.size());
                for (QueueStore.Track track : tracks) {
                    writeField(output, track.id());
                    // A server can send very long names; keep the song in the history with them shortened.
                    writeField(output, QueueStore.clip(track.title(), FIELD_LIMIT));
                    writeField(output, QueueStore.clip(track.artist(), FIELD_LIMIT));
                    writeField(output, QueueStore.clip(track.album(), FIELD_LIMIT));
                    writeField(output, track.cover());
                    writeField(output, track.albumId());
                    writeField(output, track.artistId());
                    output.writeInt(track.seconds());
                }
            }
            Files.move(pending, destination, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
        } finally {
            Files.deleteIfExists(pending);
        }
    }

    private static String readField(DataInputStream input) throws IOException {
        String value = input.readUTF();
        if (value.length() > FIELD_LIMIT) throw new IOException("History field too large");
        return value;
    }

    private static void writeField(DataOutputStream output, String value) throws IOException {
        if (value.length() > FIELD_LIMIT) throw new IOException("History field too large");
        output.writeUTF(value);
    }
}
