package es.mmusic.android;

import java.io.InterruptedIOException;
import java.net.HttpURLConnection;
import java.util.concurrent.Executor;

final class RequestCancellation {
    private final Executor disconnects;
    private HttpURLConnection connection;
    private boolean cancelled;

    RequestCancellation(Executor disconnects) {
        this.disconnects = disconnects;
    }

    synchronized void check() throws InterruptedIOException {
        if (cancelled || Thread.currentThread().isInterrupted()) throw new InterruptedIOException();
    }

    synchronized void attach(HttpURLConnection pending) throws InterruptedIOException {
        check();
        connection = pending;
    }

    synchronized void release(HttpURLConnection completed) {
        if (connection == completed) connection = null;
    }

    void cancel() {
        HttpURLConnection pending;
        synchronized (this) {
            cancelled = true;
            pending = connection;
            connection = null;
        }
        if (pending != null) disconnects.execute(pending::disconnect);
    }
}
