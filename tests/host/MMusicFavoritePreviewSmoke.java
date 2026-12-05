package es.mmusic.android;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

public final class MMusicFavoritePreviewSmoke {
    public static void main(String[] args) throws Exception {
        Path directory = Files.createTempDirectory("mmusic-favorites");
        try {
            LibraryPreviewStore store = new LibraryPreviewStore(directory);
            require(store.loadFavorites("account") == null, "absent snapshot");
            ArrayList<Navidrome.Item> favorites = new ArrayList<>();
            for (int i = 0; i < 430; i++) favorites.add(item(Navidrome.Kind.SONG, "pista-" + i));
            favorites.add(item(Navidrome.Kind.ALBUM, "album"));
            favorites.add(item(Navidrome.Kind.ARTIST, "artista"));
            store.saveFavorites("account", favorites);
            LibraryPreviewStore reopened = new LibraryPreviewStore(directory);
            List<Navidrome.Item> saved = reopened.loadFavorites("account");
            require(saved.size() == 402 && saved.get(399).id.equals("pista-399"), "bounded per type and preserves order");
            require(saved.get(400).kind == Navidrome.Kind.ALBUM && saved.get(401).kind == Navidrome.Kind.ARTIST,
                    "large song lists leave room for albums and artists");
            Navidrome.Item song = saved.get(0);
            require(song.name.equals("Canción") && song.starred && song.seconds == 90 && song.cover.equals("portada")
                    && song.albumId.equals("álbum-id") && song.artistId.equals("artista-id"), "track metadata survives");
            require(reopened.loadFavorites("different") == null, "account isolation");
            reopened.updateFavorites("account", song, false);
            require(reopened.loadFavorites("account").get(0).id.equals("pista-1"), "confirmed removal");
            reopened.updateFavorites("account", song, true);
            require(reopened.loadFavorites("account").get(0).id.equals("pista-0"), "confirmed addition");
            reopened.saveFavorites("account", List.of());
            require(reopened.loadFavorites("account").isEmpty(), "empty list replaces stale entries");
            verifyRanking(reopened, favorites);
        } finally {
            try (var files = Files.list(directory)) {
                for (Path file : files.toList()) Files.delete(file);
            }
            Files.delete(directory);
        }
        System.out.println("OK — library previews preserve favorites, ranking counts, confirmed edits and account isolation.");
    }

    private static void verifyRanking(LibraryPreviewStore store, List<Navidrome.Item> favorites) throws Exception {
        long savedAt = 123_456_789;
        Navidrome.Item first = new Navidrome.Item(Navidrome.Kind.SONG,
                new QueueStore.Track("top", "Una canción", "Artista", "Álbum", "portada", "álbum-id", "artista-id"),
                0, 0, 102, 123, false);
        ArrayList<Navidrome.Item> ranked = new ArrayList<>();
        ranked.add(first);
        ranked.addAll(favorites);
        store.saveRanking("account", savedAt, ranked);
        require(store.loadRanking("other", savedAt) == null && store.loadRanking("account", savedAt - 1) == null,
                "ranking rejects a different account and a future date");
        LibraryPreviewStore.Ranking ranking = store.loadRanking("account", savedAt);
        require(ranking.savedAt() == savedAt && ranking.items().size() == Navidrome.RANK_LIMIT, "dated top 50");
        Navidrome.Item restored = ranking.items().get(0);
        require(restored.plays == 123 && !restored.starred && restored.albumId.equals("álbum-id"),
                "ranking preserves counts, links and star status");
        store.updateRanking("account", first, true, savedAt + 1_000);
        LibraryPreviewStore.Ranking updated = store.loadRanking("account", savedAt + 1_000);
        require(updated.items().get(0).starred && updated.savedAt() == savedAt, "a favorite edit does not extend freshness");
        require(store.loadFavorites("account").isEmpty(), "ranking uses a separate file");
    }

    private static Navidrome.Item item(Navidrome.Kind kind, String id) {
        return new Navidrome.Item(kind, new QueueStore.Track(id, "Canción", "Artista", "Álbum", "portada",
                "álbum-id", "artista-id"), 4, 2025, 90);
    }

    private static void require(boolean valid, String label) {
        if (!valid) throw new AssertionError(label);
    }
}
