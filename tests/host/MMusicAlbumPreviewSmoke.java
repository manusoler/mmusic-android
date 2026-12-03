package es.mmusic.android;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;

public final class MMusicAlbumPreviewSmoke {
    public static void main(String[] args) throws Exception {
        Path directory = Files.createTempDirectory("mmusic-album-preview");
        Path file = directory.resolve("album-preview.bin");
        AlbumPreviewStore store = new AlbumPreviewStore(directory);
        Navidrome.AlbumOrder order = Navidrome.AlbumOrder.RECENT;
        long now = System.currentTimeMillis();
        try {
            require(store.load("account", order, now).isEmpty(), "missing snapshot");
            List<Navidrome.Item> batch = new ArrayList<>();
            for (int i = 0; i < Navidrome.ALBUM_PAGE + 3; i++) {
                batch.add(new Navidrome.Item("id" + i, "Álbum " + i, "Björk", "cover+" + i));
            }
            store.save("account", order, now, batch);
            List<Navidrome.Item> saved = store.load("account", order, now + 100);
            require(saved.size() == Navidrome.ALBUM_PAGE && saved.get(0).artist.equals("Björk")
                    && saved.get(2).cover.equals("cover+2") && saved.get(2).name.equals("Álbum 2"), "first page snapshot");
            require(store.load("other", order, now).isEmpty(), "different account");
            require(store.load("account", Navidrome.AlbumOrder.ARTIST, now).isEmpty(), "different sort");
            require(store.load("account", order, now + TimeUnit.DAYS.toMillis(8)).isEmpty(), "expired snapshot");
            require(store.load("account", order, now - 1).isEmpty(), "future snapshot");
            store.save("account", order, now, List.of());
            require(store.load("account", order, now).isEmpty(), "empty server response replaces old metadata");
            Files.write(file, new byte[600 * 1_024]);
            require(store.load("account", order, now).isEmpty(), "oversized file rejected");
        } finally {
            Files.deleteIfExists(file);
            Files.delete(directory);
        }
        System.out.println("OK — catalogue preview bounds, account isolation and expiry.");
    }

    private static void require(boolean valid, String label) {
        if (!valid) throw new AssertionError(label);
    }
}
