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

final class LibraryPreviewStore {
    private static final int FORMAT = 1;
    private static final int PER_KIND = 400;
    private static final int MAX_FIELD = 512;
    private static final int MAX_BYTES = 2 * 1_024 * 1_024;
    private static final int BYTES_PER_KIND = 600 * 1_024;
    private static final Object WRITES = new Object();
    private final Path file;
    private final Path rankingFile;

    record Ranking(long savedAt, List<Navidrome.Item> items) {}

    LibraryPreviewStore(Path directory) {
        file = directory.resolve("favorites-preview.bin");
        rankingFile = directory.resolve("rank-preview.bin");
    }

    List<Navidrome.Item> loadFavorites(String account) throws IOException {
        try {
            if (Files.size(file) > MAX_BYTES) return null;
            try (DataInputStream input = new DataInputStream(new BufferedInputStream(Files.newInputStream(file)))) {
                if (input.readInt() != FORMAT || !account.equals(input.readUTF())) return null;
                int count = input.readInt();
                if (count < 0 || count > PER_KIND * 3) throw new IOException("Invalid favorite count");
                ArrayList<Navidrome.Item> items = new ArrayList<>(count);
                for (int i = 0; i < count; i++) items.add(readItem(input, false));
                return items;
            }
        } catch (NoSuchFileException absent) {
            return null;
        }
    }

    Ranking loadRanking(String account, long now) throws IOException {
        try {
            if (Files.size(rankingFile) > MAX_BYTES) return null;
            try (DataInputStream input = new DataInputStream(new BufferedInputStream(Files.newInputStream(rankingFile)))) {
                if (input.readInt() != FORMAT || !account.equals(input.readUTF())) return null;
                long savedAt = input.readLong();
                int count = input.readInt();
                if (savedAt <= 0 || savedAt > now || count < 0 || count > Navidrome.RANK_LIMIT) return null;
                ArrayList<Navidrome.Item> items = new ArrayList<>(count);
                for (int i = 0; i < count; i++) items.add(readItem(input, true));
                return new Ranking(savedAt, items);
            }
        } catch (NoSuchFileException absent) {
            return null;
        }
    }

    void saveRanking(String account, long now, List<Navidrome.Item> items) throws IOException {
        synchronized (WRITES) {
            writeRanking(account, now, items);
        }
    }

    void updateRanking(String account, Navidrome.Item changed, boolean starred, long now) throws IOException {
        if (changed.kind != Navidrome.Kind.SONG) return;
        synchronized (WRITES) {
            Ranking ranking = loadRanking(account, now);
            if (ranking == null) return;
            boolean adjusted = false;
            for (Navidrome.Item item : ranking.items()) {
                if (FavoriteItems.matches(item, changed) && item.starred != starred) {
                    item.starred = starred;
                    adjusted = true;
                }
            }
            if (adjusted) writeRanking(account, ranking.savedAt(), ranking.items());
        }
    }

    private void writeRanking(String account, long savedAt, List<Navidrome.Item> items) throws IOException {
        ArrayList<Navidrome.Item> selected = new ArrayList<>(Navidrome.RANK_LIMIT);
        for (Navidrome.Item item : items) {
            if (selected.size() == Navidrome.RANK_LIMIT) break;
            if (item.kind == Navidrome.Kind.SONG && !item.id.isEmpty() && item.id.length() <= MAX_FIELD) selected.add(item);
        }
        writeSnapshot(rankingFile, output -> {
            output.writeInt(FORMAT);
            output.writeUTF(account);
            output.writeLong(savedAt);
            output.writeInt(selected.size());
            for (Navidrome.Item item : selected) {
                writeItem(output, item);
                output.writeLong(item.plays);
                output.writeBoolean(item.starred);
            }
        });
    }

    void saveFavorites(String account, List<Navidrome.Item> items) throws IOException {
        synchronized (WRITES) {
            write(account, items);
        }
    }

    void updateFavorites(String account, Navidrome.Item item, boolean starred) throws IOException {
        synchronized (WRITES) {
            List<Navidrome.Item> items = loadFavorites(account);
            if (items == null) return;
            List<Navidrome.Item> adjusted = FavoriteItems.update(items, item, starred);
            if (adjusted != items) write(account, adjusted);
        }
    }

    private void write(String account, List<Navidrome.Item> items) throws IOException {
        int[] counts = new int[3];
        int[] bytes = new int[3];
        ArrayList<Navidrome.Item> selected = new ArrayList<>(Math.min(items.size(), PER_KIND * counts.length));
        for (Navidrome.Item item : items) {
            int kind = kindCode(item.kind);
            if (kind >= 0 && counts[kind] < PER_KIND && !item.id.isEmpty() && item.id.length() <= MAX_FIELD) {
                int upperSize = maximumItemBytes(item);
                if (bytes[kind] + upperSize <= BYTES_PER_KIND) {
                    selected.add(item);
                    counts[kind]++;
                    bytes[kind] += upperSize;
                }
            }
        }
        writeSnapshot(file, output -> {
            output.writeInt(FORMAT);
            output.writeUTF(account);
            output.writeInt(selected.size());
            for (Navidrome.Item item : selected) writeItem(output, item);
        });
    }

    @FunctionalInterface
    private interface SnapshotWriter {
        void write(DataOutputStream output) throws IOException;
    }

    private static void writeSnapshot(Path destination, SnapshotWriter writer) throws IOException {
        Path pending = Files.createTempFile(destination.getParent(), "library-preview", ".new");
        try {
            try (DataOutputStream output = new DataOutputStream(new BufferedOutputStream(Files.newOutputStream(pending)))) {
                writer.write(output);
            }
            if (Files.size(pending) <= MAX_BYTES) {
                Files.move(pending, destination, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
            }
        } finally {
            Files.deleteIfExists(pending);
        }
    }

    private static Navidrome.Item readItem(DataInputStream input, boolean ranking) throws IOException {
        Navidrome.Kind kind = switch (input.readUnsignedByte()) {
            case 0 -> Navidrome.Kind.SONG;
            case 1 -> Navidrome.Kind.ALBUM;
            case 2 -> Navidrome.Kind.ARTIST;
            default -> throw new IOException("Invalid favorite type");
        };
        String id = input.readUTF();
        if (id.isEmpty()) throw new IOException("Invalid favorite ID");
        QueueStore.Track metadata = new QueueStore.Track(id, input.readUTF(), input.readUTF(), input.readUTF(),
                input.readUTF(), input.readUTF(), input.readUTF());
        int count = input.readInt();
        int year = input.readInt();
        int seconds = input.readInt();
        if (ranking && kind != Navidrome.Kind.SONG) throw new IOException("Invalid ranked song");
        return new Navidrome.Item(kind, metadata, count, year, seconds,
                ranking ? input.readLong() : 0, !ranking || input.readBoolean());
    }

    private static void writeItem(DataOutputStream output, Navidrome.Item item) throws IOException {
        output.writeByte(kindCode(item.kind));
        output.writeUTF(item.id);
        writeLabel(output, item.name);
        writeLabel(output, item.artist);
        writeLabel(output, item.album);
        writeId(output, item.cover);
        writeId(output, item.albumId);
        writeId(output, item.artistId);
        output.writeInt(item.count);
        output.writeInt(item.year);
        output.writeInt(item.seconds);
    }

    private static int kindCode(Navidrome.Kind kind) {
        return switch (kind) {
            case SONG -> 0;
            case ALBUM -> 1;
            case ARTIST -> 2;
            default -> -1;
        };
    }

    private static int maximumItemBytes(Navidrome.Item item) {
        int characters = item.id.length() + Math.min(item.name.length(), MAX_FIELD)
                + Math.min(item.artist.length(), MAX_FIELD) + Math.min(item.album.length(), MAX_FIELD)
                + Math.min(item.cover.length(), MAX_FIELD) + Math.min(item.albumId.length(), MAX_FIELD)
                + Math.min(item.artistId.length(), MAX_FIELD);
        // Modified UTF-8 needs at most three bytes per UTF-16 code unit.
        return 27 + characters * 3;
    }

    private static void writeLabel(DataOutputStream output, String label) throws IOException {
        int end = Math.min(label.length(), MAX_FIELD);
        if (end < label.length() && Character.isHighSurrogate(label.charAt(end - 1))) end--;
        output.writeUTF(end < label.length() ? label.substring(0, end) : label);
    }

    private static void writeId(DataOutputStream output, String id) throws IOException {
        output.writeUTF(id.length() > MAX_FIELD ? "" : id);
    }
}
