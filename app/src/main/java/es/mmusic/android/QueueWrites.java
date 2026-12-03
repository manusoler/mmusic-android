package es.mmusic.android;

import java.util.concurrent.Executor;

final class QueueWrites {
    // The disk executor is serial and also orders restores with writes.
    private final Executor disk;
    private Runnable playlist;
    private Runnable cursor;
    private boolean scheduled;

    QueueWrites(Executor disk) {
        this.disk = disk;
    }

    synchronized void savePlaylist(Runnable write) {
        playlist = write;
        // The new snapshot contains its own cursor. Earlier cursors use a different revision.
        cursor = null;
        schedule();
    }

    synchronized void saveCursor(Runnable write) {
        cursor = write;
        schedule();
    }

    private void schedule() {
        if (scheduled) return;
        scheduled = true;
        disk.execute(this::writePending);
    }

    private void writePending() {
        Runnable savePlaylist;
        Runnable saveCursor;
        synchronized (this) {
            savePlaylist = playlist;
            saveCursor = cursor;
            playlist = null;
            cursor = null;
            scheduled = false;
        }
        if (savePlaylist != null) savePlaylist.run();
        if (saveCursor != null) saveCursor.run();
    }
}
