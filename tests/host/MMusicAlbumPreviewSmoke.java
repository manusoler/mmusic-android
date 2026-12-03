package es.mmusic.android;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;

public final class MMusicAlbumPreviewSmoke {
    public static void main(String[] args) throws Exception {
        Path directory = Files.createTempDirectory("mmusic-album-preview");
        Path legacy = directory.resolve("album-preview.bin");
        Path recentFile = directory.resolve("album-preview-RECENT.bin");
        Path artistFile = directory.resolve("album-preview-ARTIST.bin");
        AlbumPreviewStore store = new AlbumPreviewStore(directory);
        Navidrome.AlbumOrder order = Navidrome.AlbumOrder.RECENT;
        long now = System.currentTimeMillis();
        try {
            require(store.load("account", order, now) == null, "missing snapshot");
            List<Navidrome.Item> batch = new ArrayList<>();
            for (int i = 0; i < Navidrome.ALBUM_PAGE + 3; i++) {
                batch.add(new Navidrome.Item("id" + i, "Álbum " + i, "Björk", "cover+" + i));
            }
            store.save("account", order, now, batch, null);
            AlbumPreviewStore.Snapshot preview = store.load("account", order, now + 100);
            List<Navidrome.Item> saved = preview.albums();
            require(saved.size() == Navidrome.ALBUM_PAGE && saved.get(0).artist.equals("Björk")
                    && saved.get(2).cover.equals("cover+2") && saved.get(2).name.equals("Álbum 2"), "first page snapshot");
            require(store.load("other", order, now) == null, "different account");
            require(store.load("account", Navidrome.AlbumOrder.ARTIST, now) == null, "different sort");
            require(store.load("account", order, now + TimeUnit.DAYS.toMillis(8)) == null, "expired snapshot");
            require(store.load("account", order, now - 1) == null, "future snapshot");
            Files.move(recentFile, legacy);
            require(store.load("account", order, now).albums().size() == Navidrome.ALBUM_PAGE, "legacy file still works");
            store.save("account", Navidrome.AlbumOrder.ARTIST, now, List.of(batch.get(2)), null);
            require(store.load("account", Navidrome.AlbumOrder.ARTIST, now).albums().get(0).id.equals("id2")
                    && store.load("account", order, now).albums().get(0).id.equals("id0"), "independent sort snapshots");
            store.save("account", order, now + 100, batch, preview);
            require(!Files.exists(recentFile), "unchanged recent snapshot skips disk write");
            long nextDay = now + TimeUnit.DAYS.toMillis(1);
            store.save("account", order, nextDay, batch, preview);
            AlbumPreviewStore.Snapshot renewed = store.load("account", order, nextDay);
            require(renewed.savedAt() == nextDay && Files.exists(recentFile), "unchanged snapshot eventually renews");
            batch.set(0, new Navidrome.Item("id0", "Título actualizado", "Björk", "cover+0"));
            store.save("account", order, nextDay + 100, batch, renewed);
            AlbumPreviewStore.Snapshot updated = store.load("account", order, nextDay + 100);
            require(updated.albums().get(0).name.equals("Título actualizado"), "changed metadata writes immediately");
            store.save("account", order, nextDay + 200, List.of(), updated);
            require(store.load("account", order, nextDay + 200).albums().isEmpty(),
                    "empty server response supersedes legacy metadata");
            Files.write(recentFile, new byte[600 * 1_024]);
            require(store.load("account", order, nextDay + 200) == null, "oversized file rejected");
        } finally {
            Files.deleteIfExists(artistFile);
            Files.deleteIfExists(recentFile);
            Files.deleteIfExists(legacy);
            Files.delete(directory);
        }
        System.out.println("OK — catalogue preview per sort, account isolation, migration, expiry and write avoidance.");
    }

    private static void require(boolean valid, String label) {
        if (!valid) throw new AssertionError(label);
    }
}
