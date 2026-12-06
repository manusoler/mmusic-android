package es.mmusic.android;

import java.io.ByteArrayInputStream;
import java.io.InterruptedIOException;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLStreamHandler;
import java.nio.charset.StandardCharsets;
import java.util.ArrayDeque;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

public final class MMusicCancellationSmoke {
    public static void main(String[] args) throws Exception {
        CountDownLatch waitingForHeaders = new CountDownLatch(1);
        CountDownLatch disconnected = new CountDownLatch(1);
        AtomicInteger connections = new AtomicInteger();
        URL.setURLStreamHandlerFactory(protocol -> !"http".equals(protocol) ? null : new URLStreamHandler() {
            @Override protected HttpURLConnection openConnection(URL url) {
                connections.incrementAndGet();
                boolean slow = url.getPath().endsWith("/getAlbumList2.view");
                return new HttpURLConnection(url) {
                    @Override public int getResponseCode() throws InterruptedIOException {
                        if (slow) {
                            waitingForHeaders.countDown();
                            try {
                                if (!disconnected.await(5, TimeUnit.SECONDS)) throw new InterruptedIOException("timeout");
                            } catch (InterruptedException stopped) {
                                Thread.currentThread().interrupt();
                                throw new InterruptedIOException();
                            }
                        }
                        return 200;
                    }
                    @Override public ByteArrayInputStream getInputStream() {
                        return new ByteArrayInputStream(
                                "<subsonic-response status='ok'/>".getBytes(StandardCharsets.UTF_8));
                    }
                    @Override public java.io.ByteArrayOutputStream getOutputStream() {
                        return new java.io.ByteArrayOutputStream();
                    }
                    @Override public void connect() {}
                    @Override public boolean usingProxy() { return false; }
                    @Override public void disconnect() { if (slow) disconnected.countDown(); }
                };
            }
        });

        ArrayDeque<Runnable> scheduledDisconnects = new ArrayDeque<>();
        RequestCancellation scope = new RequestCancellation(scheduledDisconnects::add);
        Navidrome account = new Navidrome("http://mock.test", "user", "secret");
        Navidrome cancellable = account.cancellable(scope);
        FutureTask<?> request = new FutureTask<>(() -> cancellable.albums(Navidrome.AlbumOrder.TITLE, 0));
        new Thread(request, "slow-response").start();
        if (!waitingForHeaders.await(5, TimeUnit.SECONDS)) throw new AssertionError("request never started");

        scope.cancel();
        if (disconnected.getCount() != 1) throw new AssertionError("disconnect ran inline");
        scheduledDisconnects.remove().run();
        try {
            request.get(5, TimeUnit.SECONDS);
            throw new AssertionError("cancelled response accepted");
        } catch (ExecutionException stopped) {
            if (!(stopped.getCause() instanceof InterruptedIOException)) throw stopped;
        }

        try {
            cancellable.ping();
            throw new AssertionError("cancelled scope opened another connection");
        } catch (InterruptedIOException expected) {
            if (connections.get() != 1) throw new AssertionError("a second request was made in the cancelled scope");
        }
        account.ping();
        if (connections.get() != 2) throw new AssertionError("independent request affected by cancellation");
        System.out.println("OK — catalogue cancels an active connection and protects independent requests.");
    }
}
