package es.mmusic.android;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.os.Handler;
import android.os.SystemClock;
import android.util.LruCache;
import android.widget.ImageView;

import java.io.IOException;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.Executor;
import java.util.concurrent.FutureTask;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;

final class AlbumArtwork {
    private static final int MIN_CACHE_BYTES = 4 * 1024 * 1024;
    private static final int MAX_CACHE_BYTES = 32 * 1024 * 1024;
    private static final int SCROLL_DELAY_MS = 140;
    private static final long RETRY_DELAY_MS = 60_000;

    private record Key(String account, String id, int size) {}
    private record Fetch(Key image, boolean network) {}
    private record DownloadedCover(Bitmap image, byte[] data) {}

    private final Handler main;
    private final Executor disconnects;
    private final ThreadPoolExecutor io = new ThreadPoolExecutor(
            2, 2, 30, TimeUnit.SECONDS, new ArrayBlockingQueue<>(32));
    private final Set<CoverView> attached = new LinkedHashSet<>();
    private final Map<Fetch, Request> requests = new HashMap<>();
    private final LruCache<Key, Long> failures = new LruCache<>(96);
    static final class Cache extends LruCache<Key, Bitmap> {
        // An eighth of the app's memory budget keeps a few screens of grid covers decoded.
        Cache(Context context) {
            super(Math.max(MIN_CACHE_BYTES, Math.min(MAX_CACHE_BYTES,
                    context.getSystemService(android.app.ActivityManager.class).getMemoryClass() * 1024 * 1024 / 8)));
        }
        @Override protected int sizeOf(Key key, Bitmap value) { return value.getAllocationByteCount(); }

        Bitmap atLeast(Key key) {
            Bitmap bitmap = get(key);
            if (bitmap != null) return bitmap;
            for (int size = key.size + ArtworkDiskCache.SMALL; size <= ArtworkDiskCache.LARGE;
                    size += ArtworkDiskCache.SMALL) {
                bitmap = get(new Key(key.account, key.id, size));
                if (bitmap != null) return bitmap;
            }
            return null;
        }
    }

    private final Cache images;
    private final ArtworkDiskCache disk;
    private boolean visible;
    private boolean networkAllowed = true;

    AlbumArtwork(Handler main, Cache images, ArtworkDiskCache disk, Executor disconnects) {
        this.main = main;
        this.images = images;
        this.disk = disk;
        this.disconnects = disconnects;
        io.allowCoreThreadTimeOut(true);
    }

    void setVisible(boolean visible) {
        this.visible = visible;
        updateRequests();
    }

    void setNetworkAllowed(boolean allowed) {
        if (networkAllowed == allowed) return;
        networkAllowed = allowed;
        updateRequests();
    }

    private void updateRequests() {
        for (CoverView view : attached) {
            view.cancel(true);
            if (visible) view.refresh();
        }
    }

    void clear() {
        for (CoverView view : attached) {
            view.cancel(true);
            view.placeholder();
        }
        images.evictAll();
        failures.evictAll();
    }

    void trim(boolean aggressive) {
        if (aggressive) images.evictAll();
        else images.trimToSize(images.maxSize() / 4);
    }

    void close(boolean retainCache) {
        setVisible(false);
        if (!retainCache) images.evictAll();
        io.shutdownNow();
    }

    private void enqueue(CoverView view) {
        Key key = view.key;
        if (!visible || !view.isAttachedToWindow() || key == null || view.request != null) return;
        Bitmap cached = images.atLeast(key);
        if (cached != null) {
            view.show(cached);
            return;
        }
        Long failedAt = failures.get(key);
        boolean retry = failedAt == null || SystemClock.elapsedRealtime() - failedAt >= RETRY_DELAY_MS;
        Fetch fetch = new Fetch(key, networkAllowed && view.download && retry);
        Request existing = requests.get(fetch);
        if (existing != null) {
            existing.join(view);
            return;
        }
        Request request = new Request(fetch, view.account);
        request.join(view);
        requests.put(fetch, request);
        try {
            io.execute(request.task);
        } catch (RejectedExecutionException saturated) {
            requests.remove(fetch);
            view.request = null;
        }
    }

    private void unsubscribe(CoverView view, boolean force) {
        Request request = view.request;
        if (request == null) return;
        view.request = null;
        request.targets.remove(view);
        // A download already on the wire is cheaper to finish and keep than to fetch again later,
        // so recycling a row during a fling only drops requests that are still waiting.
        if (request.targets.isEmpty() && (force || !request.fetch.network || !request.started)) {
            requests.remove(request.fetch);
            if (request.cancellation != null) request.cancellation.cancel();
            request.task.cancel(true);
            io.remove(request.task);
        }
    }

    private final class Request {
        final Fetch fetch;
        final Set<CoverView> targets = new LinkedHashSet<>();
        final FutureTask<Void> task;
        final RequestCancellation cancellation;
        volatile boolean started;

        Request(Fetch fetch, Navidrome account) {
            this.fetch = fetch;
            cancellation = fetch.network ? new RequestCancellation(disconnects) : null;
            task = new FutureTask<>(() -> {
                started = true;
                Key key = fetch.image;
                Bitmap cached = readCachedCover(key);
                DownloadedCover downloaded = cached == null && cancellation != null
                        ? downloadCover(account, key, cancellation) : null;
                Bitmap bitmap = downloaded == null ? cached : downloaded.image;
                main.post(() -> {
                    if (requests.get(fetch) != this) return;
                    requests.remove(fetch);
                    if (bitmap == null) {
                        if (fetch.network) failures.put(key, SystemClock.elapsedRealtime());
                    } else {
                        images.put(key, bitmap);
                    }
                    for (CoverView view : targets) {
                        view.request = null;
                        if (bitmap != null) view.show(bitmap);
                    }
                });
                if (downloaded != null && !Thread.currentThread().isInterrupted()) {
                    try {
                        disk.save(key.account, key.id, key.size, downloaded.data, System.currentTimeMillis());
                    } catch (IOException ignored) {
                        // The decoded cover is already available to the view.
                    }
                }
                return null;
            });
        }

        void join(CoverView view) {
            targets.add(view);
            view.request = this;
        }
    }

    private Bitmap readCachedCover(Key key) {
        try {
            byte[] data = disk.readAtLeast(key.account, key.id, key.size, System.currentTimeMillis());
            return data == null || Thread.currentThread().isInterrupted() ? null : decode(data, key.size);
        } catch (IOException | RuntimeException ignored) {
            return null;
        }
    }

    private static DownloadedCover downloadCover(Navidrome account, Key key, RequestCancellation cancellation) {
        try {
            byte[] data = ArtworkDownload.read(account, key.id, key.size, cancellation);
            cancellation.check();
            Bitmap bitmap = decode(data, key.size);
            return bitmap == null ? null : new DownloadedCover(bitmap, data);
        } catch (IOException | RuntimeException ignored) {
            return null;
        }
    }

    static Bitmap decode(byte[] data, int size) {
        BitmapFactory.Options options = new BitmapFactory.Options();
        options.inJustDecodeBounds = true;
        BitmapFactory.decodeByteArray(data, 0, data.length, options);
        int edge = Math.max(options.outWidth, options.outHeight);
        if (options.outWidth <= 0 || options.outHeight <= 0 || edge > 16_384) return null;
        options.inJustDecodeBounds = false;
        options.inSampleSize = 1;
        while (edge / options.inSampleSize > size * 2) options.inSampleSize *= 2;
        return BitmapFactory.decodeByteArray(data, 0, data.length, options);
    }

    final class CoverView extends ImageView {
        private final Runnable load = () -> enqueue(this);
        private final int placeholderTint;
        private Navidrome account;
        private Key key;
        private Request request;
        private boolean displayed;
        private boolean download;

        CoverView(Context context, int placeholderTint) {
            super(context);
            this.placeholderTint = placeholderTint;
            setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
            setClipToOutline(true);
            placeholder();
        }

        void bind(Navidrome account, String id, int pixels) {
            bind(account, id, pixels, true);
        }

        void bind(Navidrome account, String id, int pixels, boolean download) {
            int size = pixels <= ArtworkDiskCache.SMALL ? ArtworkDiskCache.SMALL
                    : pixels <= ArtworkDiskCache.MEDIUM ? ArtworkDiskCache.MEDIUM : ArtworkDiskCache.LARGE;
            if (account == this.account && this.download == download
                    && (key == null ? id.isEmpty() : key.size == size && key.id.equals(id))) return;
            Key next = id.isEmpty() ? null : new Key(account.identity, id, size);
            cancel(false);
            this.account = account;
            this.download = download;
            key = next;
            placeholder();
            refresh();
        }

        @Override protected void onAttachedToWindow() {
            super.onAttachedToWindow();
            attached.add(this);
            refresh();
        }

        @Override protected void onDetachedFromWindow() {
            cancel(false);
            attached.remove(this);
            super.onDetachedFromWindow();
        }

        private void refresh() {
            if (visible && isAttachedToWindow() && key != null && !displayed) {
                Bitmap cached = images.atLeast(key);
                if (cached != null) show(cached);
                else if (request == null) {
                    removeCallbacks(load);
                    postDelayed(load, SCROLL_DELAY_MS);
                }
            }
        }

        private void cancel(boolean force) {
            removeCallbacks(load);
            unsubscribe(this, force);
        }

        private void placeholder() {
            displayed = false;
            setScaleType(ScaleType.CENTER_INSIDE);
            setColorFilter(placeholderTint);
            setImageResource(R.drawable.ic_albums);
        }

        private void show(Bitmap bitmap) {
            displayed = true;
            setScaleType(ScaleType.CENTER_CROP);
            clearColorFilter();
            setImageBitmap(bitmap);
        }
    }
}
