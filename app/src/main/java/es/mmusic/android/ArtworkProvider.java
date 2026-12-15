package es.mmusic.android;

import android.content.ContentProvider;
import android.content.ContentValues;
import android.database.Cursor;
import android.net.Uri;
import android.os.Binder;
import android.os.Bundle;
import android.os.ParcelFileDescriptor;
import android.os.Process;

import java.io.FileNotFoundException;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.util.Set;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;

/**
 * Album covers for the screens that show what is playing outside the app: Android Auto, a car or headset over
 * Bluetooth (AVRCP cover art) and the system's media controls. They read the cover from the content:// URI that
 * every queue item carries. Only those readers are served, and a cover is downloaded only when the app itself
 * would download it: never while saving data.
 */
public final class ArtworkProvider extends ContentProvider {
    private static final int SIZE = ArtworkDiskCache.MEDIUM;
    private static final int[] CACHE_SIZES = {SIZE, ArtworkDiskCache.LARGE, ArtworkDiskCache.SMALL};
    /** Apps that show the cover of the song playing: Android Auto, Android Automotive, Bluetooth and System UI. */
    private static final Set<String> READERS = Set.of(
            "com.google.android.projection.gearhead",
            "com.android.car.media", "com.android.car.carlauncher",
            "com.android.bluetooth", "com.google.android.bluetooth",
            "com.android.systemui");
    private final ThreadPoolExecutor disconnects = new ThreadPoolExecutor(
            0, 1, 15, TimeUnit.SECONDS, new LinkedBlockingQueue<>());
    private ArtworkDiskCache disk;
    private ConnectionStore connection;
    private DataUsage dataUsage;

    @Override public boolean onCreate() {
        // Runs while the app starts: everything that reads from disk waits for the first cover.
        return true;
    }

    private synchronized void open() {
        if (disk != null) return;
        disk = new ArtworkDiskCache(getContext().getCacheDir().toPath().resolve("artwork"));
        connection = new ConnectionStore(getContext());
        dataUsage = new DataUsage(getContext());
    }

    @Override public ParcelFileDescriptor openFile(Uri uri, String mode) throws FileNotFoundException {
        String[] cover = MusicTrack.artwork(uri);
        if (!"r".equals(mode) || cover == null || !mayRead()) throw new FileNotFoundException();
        open();
        byte[] image;
        try {
            image = read(cover[0], cover[1]);
        } catch (Exception e) {
            image = null;
        }
        if (image == null) throw new FileNotFoundException();
        return openPipeHelper(uri, "image/*", null, image, (output, ignoredUri, type, options, bytes) -> {
            try (OutputStream stream = new FileOutputStream(output.getFileDescriptor())) {
                stream.write(bytes);
            } catch (IOException ignored) {
                // The reader closed its end: it no longer wants the image.
            }
        });
    }

    private boolean mayRead() {
        int uid = Binder.getCallingUid();
        if (uid == Process.myUid() || uid < Process.FIRST_APPLICATION_UID) return true;
        try {
            String reader = getCallingPackage();
            return reader != null && READERS.contains(reader);
        } catch (SecurityException unverified) {
            return false;
        }
    }

    private byte[] read(String identity, String id) throws Exception {
        Navidrome account = connection.load();
        if (account == null || !account.identity.equals(identity)) return null;
        long now = System.currentTimeMillis();
        for (int size : CACHE_SIZES) {
            try {
                byte[] cached = disk.read(account.identity, id, size, now);
                if (cached != null) return cached;
            } catch (IOException ignored) {
                // A cache miss does not prevent loading an allowed cover.
            }
        }
        if (dataUsage.shouldSave()) return null;
        byte[] bytes = ArtworkDownload.read(account, id, SIZE, new RequestCancellation(disconnects));
        // Keep only what decodes as an image, as the app's own loaders do.
        if (AlbumArtwork.decode(bytes, SIZE) == null) return null;
        try {
            disk.save(account.identity, id, SIZE, bytes, now);
        } catch (IOException ignored) {
            // The cover can still be served this time.
        }
        return bytes;
    }

    @Override public String getType(Uri uri) {
        return MusicTrack.artwork(uri) == null ? null : "image/*";
    }

    @Override public Cursor query(Uri uri, String[] projection, String selection, String[] selectionArgs,
                                  String sortOrder) {
        return null;
    }

    @Override public Cursor query(Uri uri, String[] projection, Bundle queryArgs,
                                  android.os.CancellationSignal cancellationSignal) {
        return null;
    }

    @Override public Uri insert(Uri uri, ContentValues values) {
        throw new UnsupportedOperationException();
    }

    @Override public int delete(Uri uri, String selection, String[] selectionArgs) {
        throw new UnsupportedOperationException();
    }

    @Override public int update(Uri uri, ContentValues values, String selection, String[] selectionArgs) {
        throw new UnsupportedOperationException();
    }
}
