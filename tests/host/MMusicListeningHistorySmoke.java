package es.mmusic.android;

import java.io.DataOutputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

public final class MMusicListeningHistorySmoke {
    public static void main(String[] args) throws Exception {
        Path directory = Files.createTempDirectory("mmusic-history");
        String account = "a".repeat(64);
        String other = "b".repeat(64);
        ListeningHistory history = new ListeningHistory(directory);
        try {
            require(history.load(account).isEmpty(), "empty history");
            for (int i = 0; i < 53; i++) history.record(account, track(i));
            List<QueueStore.Track> recent = history.load(account);
            require(recent.size() == 50 && recent.get(0).equals(track(52)) && recent.get(49).equals(track(3)),
                    "bounded most recent history");
            history.record(account, track(7));
            recent = new ListeningHistory(directory).load(account);
            require(recent.get(0).equals(track(7)) && recent.size() == 50
                    && recent.stream().filter(track(7)::equals).count() == 1, "unique tracks after replay");
            require(history.load(other).isEmpty(), "account isolation");
            history.record(other, track(0));
            require(history.load(other).equals(List.of(track(0))) && history.load(account).get(0).equals(track(7)),
                    "multiple accounts stay isolated");
            Path file = directory.resolve("listening-" + account + ".bin");
            try (DataOutputStream old = new DataOutputStream(Files.newOutputStream(file))) {
                old.writeInt(1);
                old.writeInt(1);
                for (String field : List.of("anterior", "Canción anterior", "Artista", "Álbum", "portada")) {
                    old.writeUTF(field);
                }
            }
            QueueStore.Track legacy = history.load(account).get(0);
            require(legacy.id().equals("anterior") && legacy.albumId().isEmpty() && legacy.artistId().isEmpty()
                    && legacy.seconds() == 0,
                    "legacy history still loads");
            history.record(account, track(9));
            require(history.load(account).equals(List.of(track(9), legacy)), "keeps legacy tracks after recording");
            Navidrome.Item item = new Navidrome.Item(history.load(account).get(0));
            require(item.albumId.equals("álbum") && item.artistId.equals("artista") && item.seconds == 189,
                    "restores links and length in the catalog");
            try (DataOutputStream old = new DataOutputStream(Files.newOutputStream(file))) {
                old.writeInt(2);
                old.writeInt(1);
                for (String field : List.of("previa", "Canción previa", "Artista", "Álbum", "", "álbum", "artista")) {
                    old.writeUTF(field);
                }
            }
            QueueStore.Track before = history.load(account).get(0);
            require(before.id().equals("previa") && before.artistId().equals("artista") && before.seconds() == 0,
                    "history saved before song lengths still loads");
            Files.writeString(file, "broken");
            try {
                history.load(account);
                throw new AssertionError("corrupted history accepted");
            } catch (IOException expected) {}
            history.record(account, track(9));
            require(history.load(account).equals(List.of(track(9))), "recovery after corruption");
            history.record(account, new QueueStore.Track("larga", "t".repeat(600), "a", "b", "", "", ""));
            QueueStore.Track longest = history.load(account).get(0);
            require(longest.id().equals("larga") && longest.title().length() == 512, "long names are shortened, not dropped");
        } finally {
            try (var files = Files.list(directory)) {
                for (Path file : files.toList()) Files.delete(file);
            }
            Files.delete(directory);
        }
        System.out.println("OK — local history survives reopening, removes duplicates and isolates accounts.");
    }

    private static QueueStore.Track track(int index) {
        return new QueueStore.Track("pista-" + index, "Canción " + index, "Björk", "Álbum", "portada", "álbum", "artista",
                180 + index);
    }

    private static void require(boolean valid, String label) {
        if (!valid) throw new AssertionError(label);
    }
}
