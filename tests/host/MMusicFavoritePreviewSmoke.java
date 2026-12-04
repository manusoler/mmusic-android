package es.mmusic.android;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

public final class MMusicFavoritePreviewSmoke {
    public static void main(String[] args) throws Exception {
        Path directory = Files.createTempDirectory("mmusic-favorites");
        try {
            FavoritePreviewStore store = new FavoritePreviewStore(directory);
            require(store.load("account") == null, "absent snapshot");
            ArrayList<Navidrome.Item> favorites = new ArrayList<>();
            for (int i = 0; i < 430; i++) favorites.add(item(Navidrome.Kind.SONG, "pista-" + i));
            favorites.add(item(Navidrome.Kind.ALBUM, "album"));
            favorites.add(item(Navidrome.Kind.ARTIST, "artista"));
            store.save("account", favorites);
            FavoritePreviewStore reopened = new FavoritePreviewStore(directory);
            List<Navidrome.Item> saved = reopened.load("account");
            require(saved.size() == 402 && saved.get(399).id.equals("pista-399"), "bounded per type and preserves order");
            require(saved.get(400).kind == Navidrome.Kind.ALBUM && saved.get(401).kind == Navidrome.Kind.ARTIST,
                    "large song lists leave room for albums and artists");
            Navidrome.Item song = saved.get(0);
            require(song.name.equals("Canción") && song.starred && song.seconds == 90 && song.cover.equals("portada")
                    && song.albumId.equals("álbum-id") && song.artistId.equals("artista-id"), "track metadata survives");
            require(reopened.load("different") == null, "account isolation");
            reopened.update("account", song, false);
            require(reopened.load("account").get(0).id.equals("pista-1"), "confirmed removal");
            reopened.update("account", song, true);
            require(reopened.load("account").get(0).id.equals("pista-0"), "confirmed addition");
            reopened.save("account", List.of());
            require(reopened.load("account").isEmpty(), "empty list replaces stale entries");
        } finally {
            try (var files = Files.list(directory)) {
                for (Path file : files.toList()) Files.delete(file);
            }
            Files.delete(directory);
        }
        System.out.println("OK — local favorites preserve order, links, confirmed edits and account isolation.");
    }

    private static Navidrome.Item item(Navidrome.Kind kind, String id) {
        return new Navidrome.Item(kind, new QueueStore.Track(id, "Canción", "Artista", "Álbum", "portada",
                "álbum-id", "artista-id"), 4, 2025, 90);
    }

    private static void require(boolean valid, String label) {
        if (!valid) throw new AssertionError(label);
    }
}
