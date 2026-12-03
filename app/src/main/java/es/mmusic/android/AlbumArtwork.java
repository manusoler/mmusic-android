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
import java.util.concurrent.FutureTask;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;

final class AlbumArtwork {
    private static final int CACHE_BYTES = 4 * 1024 * 1024;
    private static final int SCROLL_DELAY_MS = 140;
    private static final long RETRY_DELAY_MS = 60_000;

    private record Key(String account, String id, int size) {}

    private final Handler main;
    private final ThreadPoolExecutor io = new ThreadPoolExecutor(
            2, 2, 30, TimeUnit.SECONDS, new ArrayBlockingQueue<>(32));
    private final Set<CoverView> attached = new LinkedHashSet<>();
    private final Map<Key, Request> requests = new HashMap<>();
    private final LruCache<Key, Long> failures = new LruCache<>(96);
    static final class Cache extends LruCache<Key, Bitmap> {
        Cache() { super(CACHE_BYTES); }
        @Override protected int sizeOf(Key key, Bitmap value) { return value.getAllocationByteCount(); }
    }

    private final Cache images;
    private boolean visible;
    private boolean networkAllowed = true;

    AlbumArtwork(Handler main, Cache images) {
        this.main = main;
        this.images = images;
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
        if (visible && networkAllowed) {
            for (CoverView view : attached) view.refresh();
        } else {
            for (CoverView view : attached) view.cancel();
        }
    }

    void clear() {
        for (CoverView view : attached) {
            view.cancel();
            view.placeholder();
        }
        images.evictAll();
        failures.evictAll();
    }

    void trim(boolean aggressive) {
        if (aggressive) images.evictAll();
        else images.trimToSize(CACHE_BYTES / 4);
    }

    void close(boolean retainCache) {
        setVisible(false);
        if (!retainCache) images.evictAll();
        io.shutdownNow();
    }

    private void enqueue(CoverView view) {
        Key key = view.key;
        if (!visible || !view.isAttachedToWindow() || key == null) return;
        Bitmap cached = images.get(key);
        if (cached != null) {
            view.show(cached);
            return;
        }
        if (!networkAllowed || !view.download) return;
        Long failedAt = failures.get(key);
        if (failedAt != null && SystemClock.elapsedRealtime() - failedAt < RETRY_DELAY_MS) return;
        Request existing = requests.get(key);
        if (existing != null) {
            existing.targets.add(view);
            return;
        }
        Request request = new Request(key, view.account);
        request.targets.add(view);
        requests.put(key, request);
        try {
            io.execute(request.task);
        } catch (RejectedExecutionException saturated) {
            requests.remove(key);
        }
    }

    private void unsubscribe(CoverView view) {
        if (view.key == null) return;
        Request request = requests.get(view.key);
        if (request != null && request.targets.remove(view) && request.targets.isEmpty()) {
            requests.remove(view.key);
            request.task.cancel(true);
            io.remove(request.task);
        }
    }

    private final class Request {
        final Set<CoverView> targets = new LinkedHashSet<>();
        final FutureTask<Void> task;

        Request(Key key, Navidrome account) {
            task = new FutureTask<>(() -> {
                Bitmap result = null;
                try {
                    byte[] data = ArtworkDownload.read(account, key.id, key.size);
                    if (!Thread.currentThread().isInterrupted()) result = decode(data, key.size);
                } catch (IOException | RuntimeException ignored) {
                    // The placeholder remains visible.
                }
                Bitmap bitmap = result;
                main.post(() -> {
                    if (requests.get(key) != this) return;
                    requests.remove(key);
                    if (bitmap == null) {
                        failures.put(key, SystemClock.elapsedRealtime());
                    } else {
                        images.put(key, bitmap);
                        for (CoverView target : targets) target.show(bitmap);
                    }
                });
                return null;
            });
        }
    }

    private static Bitmap decode(byte[] data, int size) {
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
            int size = pixels <= 128 ? 128 : pixels <= 256 ? 256 : 384;
            if (account == this.account && this.download == download
                    && (key == null ? id.isEmpty() : key.size == size && key.id.equals(id))) return;
            Key next = id.isEmpty() ? null : new Key(account.identity, id, size);
            cancel();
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
            cancel();
            attached.remove(this);
            super.onDetachedFromWindow();
        }

        private void refresh() {
            if (visible && isAttachedToWindow() && key != null && !displayed) {
                Bitmap cached = images.get(key);
                if (cached != null) show(cached);
                else if (networkAllowed && download) postDelayed(load, SCROLL_DELAY_MS);
            }
        }

        private void cancel() {
            removeCallbacks(load);
            unsubscribe(this);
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
