package es.mmusic.android;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

public final class MMusicArtworkDiskSmoke {
    public static void main(String[] args) throws Exception {
        Path directory = Files.createTempDirectory("mmusic-art-cache");
        long now = System.currentTimeMillis();
        byte[] art = {1, 2, 3};
        try {
            ArtworkDiskCache cache = new ArtworkDiskCache(directory);
            cache.save("account", "../cover", 128, art, now);
            ArtworkDiskCache reopened = new ArtworkDiskCache(directory);
            require(Arrays.equals(reopened.read("account", "../cover", 128, now), art), "reuse after reopening");
            require(reopened.read("other", "../cover", 128, now) == null, "account isolation");
            require(reopened.read("account", "../cover", 256, now) == null, "size isolation");
            require(reopened.read("account", "../cover", 128, now + TimeUnit.DAYS.toMillis(15)) == null, "expired image");
            byte[] fullCover = {4, 5, 6};
            cache.save("account", "../cover", 384, fullCover, now);
            require(Arrays.equals(reopened.readAtLeast("account", "../cover", 128, now), art), "prefer exact size");
            require(Arrays.equals(reopened.readAtLeast("account", "../cover", 256, now), fullCover), "reuse a larger cover");
            require(reopened.readAtLeast("account", "cover", 256, now) == null, "keep cover identity");
            require(reopened.readAtLeast("other", "../cover", 256, now) == null, "larger cover account isolation");
            require(reopened.readAtLeast("account", "../cover", 256, now + TimeUnit.DAYS.toMillis(15)) == null,
                    "larger cover expiry");

            byte[] large = new byte[ArtworkDownload.MAX_BYTES];
            int covers = ArtworkDiskCache.MAX_BYTES / ArtworkDownload.MAX_BYTES + 2;
            for (int i = 0; i < covers; i++) cache.save("account", "cover-" + i, 256, large, now + i + 1);
            long bytes = 0;
            try (var files = Files.newDirectoryStream(directory)) {
                for (Path value : files) bytes += Files.size(value);
            }
            require(bytes == ArtworkDiskCache.MAX_BYTES, "byte budget");
            // Reads refresh a cover's date only once it is a day old, so read the budget test two days later.
            long later = now + TimeUnit.DAYS.toMillis(2) + covers + 1;
            require(cache.read("account", "cover-0", 256, later) == null, "oldest evicted");
            require(cache.read("account", "cover-" + (covers - 1), 256, later) != null, "newest retained");
            require(cache.read("account", "cover-2", 256, later) != null, "recently read cover kept");
            cache.save("account", "evicts-one", 256, large, later + 1);
            require(cache.read("account", "cover-2", 256, later + 2) != null, "reading refreshes the cover");
            require(cache.read("account", "cover-3", 256, later + 2) == null, "least recently used evicted");
            cache.save("account", "cover-" + (covers - 1), 256, art, later + 3);
            require(Arrays.equals(cache.read("account", "cover-" + (covers - 1), 256, later + 3), art),
                    "atomic replacement");

            for (int i = 0; i <= ArtworkDiskCache.MAX_ENTRIES; i++) {
                cache.save("account", "thumbnail-" + i, 128, art, later + 4 + i);
            }
            try (var files = Files.list(directory)) {
                require(files.count() == ArtworkDiskCache.MAX_ENTRIES, "entry count budget");
            }
            saveTogether(cache, reopened, large, later + ArtworkDiskCache.MAX_ENTRIES + 10);
            try (var files = Files.newDirectoryStream(directory)) {
                long sharedBytes = 0;
                int count = 0;
                for (Path file : files) {
                    sharedBytes += Files.size(file);
                    count++;
                }
                require(sharedBytes <= ArtworkDiskCache.MAX_BYTES && count <= ArtworkDiskCache.MAX_ENTRIES,
                        "activity and playback share the same disk budget");
            }
        } finally {
            try (var files = Files.newDirectoryStream(directory)) {
                for (Path file : files) Files.delete(file);
            }
            Files.delete(directory);
        }
        System.out.println("OK — disk artwork reuse, expiry, isolation and concurrent cache budgets.");
    }

    private static void saveTogether(ArtworkDiskCache first, ArtworkDiskCache second, byte[] bytes, long now)
            throws Exception {
        var executor = Executors.newFixedThreadPool(2);
        CountDownLatch start = new CountDownLatch(1);
        try {
            var activity = executor.submit(() -> {
                start.await();
                for (int i = 0; i < 16; i++) first.save("account", "activity-" + i, 128, bytes, now);
                return null;
            });
            var playback = executor.submit(() -> {
                start.await();
                for (int i = 0; i < 16; i++) second.save("account", "playback-" + i, 256, bytes, now);
                return null;
            });
            start.countDown();
            activity.get(10, TimeUnit.SECONDS);
            playback.get(10, TimeUnit.SECONDS);
        } finally {
            executor.shutdownNow();
        }
    }

    private static void require(boolean valid, String label) {
        if (!valid) throw new AssertionError(label);
    }
}
