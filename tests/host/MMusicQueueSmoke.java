package es.mmusic.android;

import java.io.DataOutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;

public final class MMusicQueueSmoke {
    public static void main(String[] args) throws Exception {
        Path directory = Files.createTempDirectory("mmusic-queue-smoke");
        QueueStore store = new QueueStore(directory);
        require(store.load("account") == null, "empty store");
        require(!store.hasSavedQueue("account"), "no saved queue on first run");

        List<QueueStore.Track> tracks = List.of(
                new QueueStore.Track("uno", "La canción", "Björk", "Álbum", "portada + única"),
                new QueueStore.Track("dos", "La segunda", "Björk", "Álbum", ""));
        QueueStore.Cursor first = new QueueStore.Cursor("v1", 0, 0, false, false, 0, 1, false, 0);
        store.save(new QueueStore.Queue("account", tracks, new int[] {1, 0}, first));
        QueueStore.Cursor resumed = new QueueStore.Cursor("v1", 1, 45_123, true, false, 40_123, 123, true, 1);
        store.saveCursor(resumed);
        QueueStore.Queue saved = store.load("account");
        require(saved.tracks().equals(tracks), "full unicode queue");
        require(saved.cursor().equals(resumed), "seek, repeat and scrobble cursor state");
        require(Arrays.equals(saved.shuffleOrder(), new int[] {1, 0}), "shuffle order");
        require(store.load("other account") == null, "isolation by account");
        require(store.hasSavedQueue("account") && !store.hasSavedQueue("other account"),
                "startup only detects the active account's queue");

        QueueStore.Cursor replaced = new QueueStore.Cursor("v2", 0, 11_000, false, false, 0, 2, false, 2);
        store.save(new QueueStore.Queue("account", tracks, new int[] {0, 1}, replaced));
        require(store.load("account").cursor().equals(replaced), "ignores cursor from previous playlist");
        Files.writeString(directory.resolve("queue-position.bin"), "truncated");
        require(store.load("account").cursor().equals(replaced), "fallback after corrupted checkpoint");
        for (int version = 1; version <= 2; version++) {
            try (DataOutputStream old = new DataOutputStream(Files.newOutputStream(directory.resolve("queue.bin")))) {
                old.writeInt(version);
                old.writeUTF("account");
                old.writeUTF("old");
                old.writeInt(0);
                old.writeLong(321);
                old.writeBoolean(false);
                old.writeBoolean(false);
                old.writeLong(0);
                old.writeLong(1);
                old.writeBoolean(false);
                old.writeInt(1);
                for (String value : List.of("track", "Title", "Artist", "Album")) old.writeUTF(value);
                if (version == 2) old.writeUTF("cover");
                old.writeInt(0);
            }
            QueueStore.Queue legacy = store.load("account");
            require(store.hasSavedQueue("account"), "startup detects legacy queue version " + version);
            require(legacy.cursor().position() == 321 && legacy.cursor().repeatMode() == 0
                    && legacy.tracks().get(0).cover().equals(version == 2 ? "cover" : ""),
                    "restores queues created before repeat mode was stored");
        }
        try (DataOutputStream broken = new DataOutputStream(Files.newOutputStream(directory.resolve("queue.bin")))) {
            broken.writeInt(3);
            broken.writeUTF("account");
        }
        require(!store.hasSavedQueue("account"), "truncated queue header does not start player");
        store.clear();
        require(store.load("account") == null, "clear removes snapshot");
        require(!store.hasSavedQueue("account"), "startup skips a cleared queue");
        try (var files = Files.list(directory)) {
            require(files.findAny().isEmpty(), "no temporary files");
        }
        Files.delete(directory);
        System.out.println("OK — queue snapshots, position, shuffle, repeat, account separation and corrupted checkpoints.");
    }

    private static void require(boolean valid, String label) {
        if (!valid) throw new AssertionError(label);
    }
}
