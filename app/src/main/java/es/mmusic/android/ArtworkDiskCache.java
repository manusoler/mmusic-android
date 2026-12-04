package es.mmusic.android;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.attribute.FileTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;

final class ArtworkDiskCache {
    static final int SMALL = 128;
    static final int MEDIUM = 256;
    static final int LARGE = 384;
    // Room for the covers of a library of several hundred albums in the sizes the screens use.
    static final int MAX_BYTES = 48 * 1_024 * 1_024;
    static final int MAX_ENTRIES = 1_536;
    private static final long MAX_AGE_MS = TimeUnit.DAYS.toMillis(14);
    private static final long TOUCH_AFTER_MS = TimeUnit.DAYS.toMillis(1);
    private static final String EXTENSION = ".cover";
    private static final Object WRITES = new Object();
    // Space used per cache directory after the last full scan plus later saves, so most saves skip the scan.
    private static final Map<Path, long[]> USAGE = new ConcurrentHashMap<>();
    private final Path directory;

    private record Entry(Path path, long bytes, long storedAt) {}

    ArtworkDiskCache(Path directory) {
        this.directory = directory;
    }

    byte[] readAtLeast(String account, String id, int size, long now) throws IOException {
        for (int candidate = size; candidate <= LARGE; candidate += SMALL) {
            byte[] data = read(account, id, candidate, now);
            if (data != null) return data;
        }
        return null;
    }

    byte[] read(String account, String id, int size, long now) throws IOException {
        Path file = file(account, id, size);
        try {
            long length = Files.size(file);
            long storedAt = Files.getLastModifiedTime(file).toMillis();
            if (length <= 0 || length > ArtworkDownload.MAX_BYTES || expired(storedAt, now)) return null;
            byte[] data = Files.readAllBytes(file);
            // Mark the cover as recently used so eviction drops the ones nobody looks at first.
            // A day's precision is enough for that, and spares a metadata write on every read.
            if (now - storedAt > TOUCH_AFTER_MS) {
                try {
                    Files.setLastModifiedTime(file, FileTime.fromMillis(now));
                } catch (IOException ignored) {
                    // A cover that cannot be touched is still valid; it just ages from its last write.
                }
            }
            return data;
        } catch (NoSuchFileException absent) {
            return null;
        }
    }

    void save(String account, String id, int size, byte[] data, long now) throws IOException {
        if (data.length == 0 || data.length > ArtworkDownload.MAX_BYTES) return;
        Path destination = file(account, id, size);
        Files.createDirectories(directory);
        Path pending = Files.createTempFile(directory, "artwork", ".new");
        try {
            Files.write(pending, data);
            Files.setLastModifiedTime(pending, FileTime.fromMillis(now));
            synchronized (WRITES) {
                makeRoom(destination, data.length, now);
                Files.move(pending, destination, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
            }
        } finally {
            Files.deleteIfExists(pending);
        }
    }

    private void makeRoom(Path destination, int newBytes, long now) throws IOException {
        long[] usage = USAGE.computeIfAbsent(directory, ignored -> new long[] {-1, 0});
        if (usage[0] >= 0 && usage[0] + newBytes <= MAX_BYTES && usage[1] + 1 <= MAX_ENTRIES) {
            usage[0] += newBytes;
            usage[1]++;
            return;
        }
        List<Entry> remaining = new ArrayList<>();
        long bytes = newBytes;
        try (var files = Files.newDirectoryStream(directory, "*" + EXTENSION)) {
            for (Path existing : files) {
                if (existing.equals(destination)) continue;
                try {
                    long storedAt = Files.getLastModifiedTime(existing).toMillis();
                    long length = Files.size(existing);
                    if (expired(storedAt, now) || length <= 0 || length > ArtworkDownload.MAX_BYTES) {
                        Files.deleteIfExists(existing);
                        continue;
                    }
                    bytes += length;
                    remaining.add(new Entry(existing, length, storedAt));
                } catch (NoSuchFileException removed) {
                    // Android may reclaim its cache directory during this scan.
                }
            }
        }
        remaining.sort(Comparator.comparingLong(Entry::storedAt));
        int evicted = 0;
        while (bytes > MAX_BYTES || remaining.size() - evicted + 1 > MAX_ENTRIES) {
            Entry oldest = remaining.get(evicted++);
            Files.deleteIfExists(oldest.path);
            bytes -= oldest.bytes;
        }
        usage[0] = bytes;
        usage[1] = remaining.size() - evicted + 1L;
    }

    private Path file(String account, String id, int size) {
        return directory.resolve(Navidrome.digest("SHA-256", account + "\n" + size + "\n" + id) + EXTENSION);
    }

    private static boolean expired(long storedAt, long now) {
        return storedAt < now - MAX_AGE_MS || storedAt > now;
    }
}
