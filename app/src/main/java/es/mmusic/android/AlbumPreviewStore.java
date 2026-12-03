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
import java.util.concurrent.TimeUnit;

final class AlbumPreviewStore {
    private static final int FORMAT = 1;
    private static final long MAX_AGE_MS = TimeUnit.DAYS.toMillis(7);
    private static final int MAX_FILE_BYTES = 512 * 1_024;
    private final Path file;

    AlbumPreviewStore(Path directory) {
        file = directory.resolve("album-preview.bin");
    }

    List<Navidrome.Item> load(String account, Navidrome.AlbumOrder order, long now) throws IOException {
        try {
            if (Files.size(file) > MAX_FILE_BYTES) return Collections.emptyList();
            try (DataInputStream input = new DataInputStream(new BufferedInputStream(Files.newInputStream(file)))) {
                if (input.readInt() != FORMAT || !account.equals(input.readUTF()) || !order.name().equals(input.readUTF())) {
                    return Collections.emptyList();
                }
                long saved = input.readLong();
                int count = input.readInt();
                if (saved < now - MAX_AGE_MS || saved > now || count < 0 || count > Navidrome.ALBUM_PAGE) {
                    return Collections.emptyList();
                }
                List<Navidrome.Item> albums = new ArrayList<>(count);
                for (int i = 0; i < count; i++) {
                    String id = input.readUTF();
                    if (id.isEmpty()) throw new IOException("Invalid album ID");
                    albums.add(new Navidrome.Item(id, input.readUTF(), input.readUTF(), input.readUTF()));
                }
                return albums;
            }
        } catch (NoSuchFileException absent) {
            return Collections.emptyList();
        }
    }

    void save(String account, Navidrome.AlbumOrder order, long now, List<Navidrome.Item> albums) throws IOException {
        Path pending = Files.createTempFile(file.getParent(), "album-preview", ".new");
        try {
            try (DataOutputStream output = new DataOutputStream(new BufferedOutputStream(Files.newOutputStream(pending)))) {
                output.writeInt(FORMAT);
                output.writeUTF(account);
                output.writeUTF(order.name());
                output.writeLong(now);
                int count = Math.min(albums.size(), Navidrome.ALBUM_PAGE);
                output.writeInt(count);
                for (int i = 0; i < count; i++) {
                    Navidrome.Item album = albums.get(i);
                    writeField(output, album.id);
                    writeField(output, album.name);
                    writeField(output, album.artist);
                    writeField(output, album.cover);
                }
            }
            if (Files.size(pending) <= MAX_FILE_BYTES) {
                Files.move(pending, file, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
            }
        } finally {
            Files.deleteIfExists(pending);
        }
    }

    private static void writeField(DataOutputStream output, String value) throws IOException {
        if (value.length() > 512) throw new IOException("Album preview field too large");
        output.writeUTF(value);
    }
}
