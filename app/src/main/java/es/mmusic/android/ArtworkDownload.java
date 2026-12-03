package es.mmusic.android;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InterruptedIOException;
import java.net.HttpURLConnection;
import java.util.concurrent.TimeUnit;

final class ArtworkDownload {
    static final int MAX_BYTES = 512 * 1024;
    private static final long DEADLINE_NANOS = TimeUnit.SECONDS.toNanos(8);

    private ArtworkDownload() {}

    static byte[] read(Navidrome account, String id, int size, RequestCancellation cancellation) throws IOException {
        cancellation.check();
        HttpURLConnection connection = Navidrome.connect(account.cover(id, size));
        connection.setConnectTimeout(3_000);
        connection.setReadTimeout(4_000);
        long deadline = System.nanoTime() + DEADLINE_NANOS;
        try {
            cancellation.attach(connection);
            int status = connection.getResponseCode();
            cancellation.check();
            if (status != HttpURLConnection.HTTP_OK) throw new IOException("Artwork unavailable");
            long length = connection.getContentLengthLong();
            if (length > MAX_BYTES) throw new IOException("Artwork too large");
            try (InputStream input = connection.getInputStream()) {
                ByteArrayOutputStream output = new ByteArrayOutputStream((int) Math.max(4_096, length));
                byte[] buffer = new byte[8_192];
                while (true) {
                    cancellation.check();
                    if (System.nanoTime() - deadline >= 0) {
                        throw new InterruptedIOException();
                    }
                    int read = input.read(buffer);
                    if (read == -1) {
                        cancellation.check();
                        return output.toByteArray();
                    }
                    if (read > MAX_BYTES - output.size()) throw new IOException("Artwork too large");
                    output.write(buffer, 0, read);
                }
            }
        } finally {
            cancellation.release(connection);
            connection.disconnect();
        }
    }
}
