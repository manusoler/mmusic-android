package es.mmusic.android;

import android.graphics.Bitmap;
import android.net.Uri;

import androidx.annotation.OptIn;
import androidx.media3.common.MediaMetadata;
import androidx.media3.common.util.BitmapLoader;
import androidx.media3.common.util.UnstableApi;

import com.google.common.util.concurrent.Futures;
import com.google.common.util.concurrent.ListenableFuture;
import com.google.common.util.concurrent.ListenableFutureTask;

import java.io.IOException;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;

@OptIn(markerClass = UnstableApi.class)
final class PlaybackArtwork implements BitmapLoader {
    private static final int SIZE = ArtworkDiskCache.MEDIUM;
    private static final int[] CACHE_SIZES = {SIZE, ArtworkDiskCache.LARGE, ArtworkDiskCache.SMALL};
    private final ArtworkDiskCache disk;
    private final ConnectionStore connection;
    private final DataUsage dataUsage;
    private final ThreadPoolExecutor worker = new ThreadPoolExecutor(
            0, 1, 15, TimeUnit.SECONDS, new LinkedBlockingQueue<>());
    private final ThreadPoolExecutor disconnects = new ThreadPoolExecutor(
            0, 1, 15, TimeUnit.SECONDS, new LinkedBlockingQueue<>());
    private Uri source;
    private byte[] embedded;
    private ListenableFutureTask<Bitmap> artwork;
    private RequestCancellation cancellation;

    PlaybackArtwork(ArtworkDiskCache disk, ConnectionStore connection, DataUsage dataUsage) {
        this.disk = disk;
        this.connection = connection;
        this.dataUsage = dataUsage;
    }

    @Override public boolean supportsMimeType(String type) {
        return type.startsWith("image/");
    }

    @Override public synchronized ListenableFuture<Bitmap> loadBitmapFromMetadata(MediaMetadata metadata) {
        if (metadata.artworkData != null && metadata.artworkData.length > 0
                && metadata.artworkData.length <= ArtworkDownload.MAX_BYTES) {
            return decodeBitmap(metadata.artworkData);
        }
        if (metadata.artworkUri != null && MusicTrack.ARTWORK_SCHEME.equals(metadata.artworkUri.getScheme())) {
            return loadBitmap(metadata.artworkUri);
        }
        // Clear any in-flight image when the next track has no usable artwork.
        cancelArtwork();
        return Futures.immediateFuture(null);
    }

    @Override public synchronized ListenableFuture<Bitmap> decodeBitmap(byte[] data) {
        if (worker.isShutdown() || data.length > ArtworkDownload.MAX_BYTES) return Futures.immediateFuture(null);
        if (data == embedded) return artwork;
        cancelArtwork();
        embedded = data;
        artwork = ListenableFutureTask.create(() -> AlbumArtwork.decode(data, SIZE));
        worker.execute(artwork);
        return artwork;
    }

    @Override public synchronized ListenableFuture<Bitmap> loadBitmap(Uri uri) {
        if (worker.isShutdown() || !MusicTrack.ARTWORK_SCHEME.equals(uri.getScheme())
                || uri.getAuthority() == null || uri.getLastPathSegment() == null) {
            return Futures.immediateFuture(null);
        }
        if (uri.equals(source)) return artwork;
        cancelArtwork();
        source = uri;
        RequestCancellation scope = new RequestCancellation(disconnects);
        cancellation = scope;
        artwork = ListenableFutureTask.create(() -> fetch(uri, scope));
        worker.execute(artwork);
        return artwork;
    }

    private Bitmap fetch(Uri uri, RequestCancellation scope) throws Exception {
        scope.check();
        Navidrome account = connection.load();
        if (account == null || !account.identity.equals(uri.getAuthority())) return null;
        String id = uri.getLastPathSegment();
        for (int size : CACHE_SIZES) {
            scope.check();
            try {
                byte[] cached = disk.read(account.identity, id, size, System.currentTimeMillis());
                Bitmap image = cached == null ? null : AlbumArtwork.decode(cached, SIZE);
                if (image != null) return image;
            } catch (IOException ignored) {
                // Cache misses do not prevent loading an allowed cover.
            }
        }
        if (dataUsage.shouldSave()) return null;
        byte[] bytes = ArtworkDownload.read(account, id, SIZE, scope);
        scope.check();
        Bitmap image = AlbumArtwork.decode(bytes, SIZE);
        if (image != null) {
            try {
                disk.save(account.identity, id, SIZE, bytes, System.currentTimeMillis());
            } catch (IOException ignored) {
                // The current image is still available.
            }
        }
        return image;
    }

    synchronized void close() {
        cancelArtwork();
        worker.shutdownNow();
        disconnects.shutdown();
    }

    private void cancelArtwork() {
        if (cancellation != null) cancellation.cancel();
        if (artwork != null) {
            artwork.cancel(true);
            worker.remove(artwork);
        }
        source = null;
        embedded = null;
        artwork = null;
        cancellation = null;
    }
}
