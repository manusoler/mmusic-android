package es.mmusic.android;

import java.io.DataOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.Arrays;
import java.util.List;

public final class MMusicQueueSmoke {
    public static void main(String[] args) throws Exception {
        Path directory = Files.createTempDirectory("mmusic-queue-smoke");
        QueueStore store = new QueueStore(directory);
        require(store.load("account") == null, "empty store");
        require(!store.hasSavedQueue("account"), "no saved queue on first run");

        List<QueueStore.Track> tracks = List.of(
                new QueueStore.Track("uno", "La canción", "Björk", "Álbum", "portada + única", "álbum-uno", "artist", 241),
                new QueueStore.Track("dos", "La segunda", "Björk", "Álbum", "", "", ""));
        QueueStore.Cursor first = new QueueStore.Cursor("v1", 0, 0, false, false, 0, 1, false, 0);
        store.save(new QueueStore.Queue("account", tracks, new int[] {1, 0}, first));
        QueueStore.Cursor resumed = new QueueStore.Cursor("v1", 1, 45_123, true, false, 40_123, 123, true, 1);
        store.saveCursor(resumed);
        QueueStore.Queue saved = store.load("account");
        require(saved.tracks().equals(tracks) && saved.tracks().get(0).seconds() == 241
                && saved.tracks().get(1).seconds() == 0, "full unicode queue with song lengths");
        require(saved.cursor().equals(resumed), "seek, repeat and scrobble cursor state");
        require(Arrays.equals(saved.shuffleOrder(), new int[] {1, 0}), "shuffle order");
        List<QueueStore.Track> huge = List.of(new QueueStore.Track("enorme", "ñ".repeat(40_000), "x", "y", "", "", ""));
        store.save(new QueueStore.Queue("account", huge, new int[] {0}, first));
        QueueStore.Track kept = store.load("account").tracks().get(0);
        require(kept.id().equals("enorme") && kept.title().length() == 16_000, "a name over 64 KB still saves the queue");
        store.save(new QueueStore.Queue("account", tracks, new int[] {1, 0}, first));
        store.saveCursor(resumed);
        require(store.load("other account") == null, "isolation by account");
        require(store.hasSavedQueue("account") && !store.hasSavedQueue("other account"),
                "startup only detects the active account's queue");

        QueueStore.Cursor replaced = new QueueStore.Cursor("v2", 0, 11_000, false, false, 0, 2, false, 2);
        store.save(new QueueStore.Queue("account", tracks, new int[] {0, 1}, replaced));
        require(store.load("account").cursor().equals(replaced), "ignores cursor from previous playlist");
        Files.writeString(directory.resolve("queue-position.bin"), "truncated");
        require(store.load("account").cursor().equals(replaced), "fallback after corrupted checkpoint");
        for (int version = 1; version <= 4; version++) {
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
                if (version >= 3) old.writeInt(2);
                old.writeInt(1);
                for (String value : List.of("track", "Title", "Artist", "Album")) old.writeUTF(value);
                if (version >= 2) old.writeUTF("cover");
                if (version >= 4) {
                    old.writeUTF("");
                    old.writeUTF("");
                }
                old.writeInt(0);
            }
            QueueStore.Queue legacy = store.load("account");
            require(store.hasSavedQueue("account"), "startup detects legacy queue version " + version);
            QueueStore.Track legacyTrack = legacy.tracks().get(0);
            require(legacy.cursor().position() == 321 && legacy.cursor().repeatMode() == (version >= 3 ? 2 : 0)
                    && legacyTrack.cover().equals(version >= 2 ? "cover" : "")
                    && legacyTrack.albumId().isEmpty() && legacyTrack.artistId().isEmpty()
                    && legacyTrack.seconds() == 0,
                    "restores queues created before track links were stored");
        }
        try (DataOutputStream broken = new DataOutputStream(Files.newOutputStream(directory.resolve("queue.bin")))) {
            broken.writeInt(3);
            broken.writeUTF("account");
        }
        require(!store.hasSavedQueue("account"), "truncated queue header does not start player");
        checkPendingWrites(store, tracks);
        store.clear();
        require(store.load("account") == null, "clear removes snapshot");
        require(!store.hasSavedQueue("account"), "startup skips a cleared queue");
        try (var files = Files.list(directory)) {
            require(files.findAny().isEmpty(), "no temporary files");
        }
        Files.delete(directory);
        System.out.println("OK — queue snapshots, position, shuffle, repeat, account separation and coalesced writes.");
    }

    private static void checkPendingWrites(QueueStore store, List<QueueStore.Track> tracks) throws IOException {
        ArrayDeque<Runnable> worker = new ArrayDeque<>();
        QueueWrites writes = new QueueWrites(worker::add);
        QueueStore.Cursor initial = new QueueStore.Cursor("new", 0, 0, true, false, 0, 0, false, 0);
        QueueStore.Cursor newest = new QueueStore.Cursor("new", 1, 21_337, true, false, 399, 0, true, 2);
        QueueStore.Queue latest = new QueueStore.Queue("account", tracks, new int[] {1, 0}, initial);

        writes.savePlaylist(() -> { throw new AssertionError("wrote an obsolete playlist"); });
        writes.saveCursor(() -> { throw new AssertionError("wrote an obsolete cursor"); });
        writes.savePlaylist(() -> {
            writes.saveCursor(() -> saveCursor(store, newest));
            try {
                store.save(latest);
            } catch (IOException error) {
                throw new UncheckedIOException(error);
            }
        });
        writes.saveCursor(() -> { throw new AssertionError("wrote a superseded position"); });
        writes.saveCursor(() -> saveCursor(store, initial));
        require(worker.size() == 1, "burst schedules one disk task");
        worker.remove().run();
        require(store.load("account").cursor().equals(initial) && worker.size() == 1,
                "write arriving during a flush remains queued");
        worker.remove().run();
        require(store.load("account").cursor().equals(newest), "restores latest position for latest queue");

        writes.saveCursor(() -> { throw new AssertionError("wrote a cursor for a cleared queue"); });
        writes.savePlaylist(() -> {
            try {
                store.clear();
            } catch (IOException error) {
                throw new UncheckedIOException(error);
            }
        });
        worker.remove().run();
        require(!store.hasSavedQueue("account"), "clearing the queue supersedes queued cursor");
    }

    private static void saveCursor(QueueStore store, QueueStore.Cursor cursor) {
        try {
            store.saveCursor(cursor);
        } catch (IOException error) {
            throw new UncheckedIOException(error);
        }
    }

    private static void require(boolean valid, String label) {
        if (!valid) throw new AssertionError(label);
    }
}
