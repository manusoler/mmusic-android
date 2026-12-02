package es.mmusic.android;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InterruptedIOException;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLStreamHandler;
import java.util.Arrays;

public final class MMusicArtworkSmoke {
    private static byte[] body;
    private static long declared;
    private static int status;
    private static boolean disconnected, opened;

    public static void main(String[] args) throws Exception {
        URL.setURLStreamHandlerFactory(protocol -> !"http".equals(protocol) ? null : new URLStreamHandler() {
            @Override protected HttpURLConnection openConnection(URL url) {
                require(url.getPath().equals("/prefix/rest/getCoverArt.view"), "cover endpoint");
                require(url.getQuery().contains("id=a%2Bb%2Fc") && url.getQuery().contains("size=256"), "encoded art and requested size");
                return new HttpURLConnection(url) {
                    @Override public int getResponseCode() { return status; }
                    @Override public long getContentLengthLong() { return declared; }
                    @Override public ByteArrayInputStream getInputStream() {
                        opened = true;
                        return new ByteArrayInputStream(body);
                    }
                    @Override public void connect() {}
                    @Override public void disconnect() { disconnected = true; }
                    @Override public boolean usingProxy() { return false; }
                };
            }
        });
        Navidrome server = new Navidrome("http://server.test/prefix", "user", "unique");
        set(new byte[]{1, 2, 3}, -1, 200);
        require(Arrays.equals(ArtworkDownload.read(server, "a+b/c", 256), body) && disconnected, "download and close");
        set(new byte[ArtworkDownload.MAX_BYTES], -1, 200);
        require(ArtworkDownload.read(server, "a+b/c", 256).length == ArtworkDownload.MAX_BYTES, "exact limit");
        set(new byte[0], ArtworkDownload.MAX_BYTES + 1, 200);
        fails(server, IOException.class);
        require(!opened && disconnected, "reject oversized declaration");
        set(new byte[ArtworkDownload.MAX_BYTES + 1], 10, 200);
        fails(server, IOException.class);
        require(opened && disconnected, "enforce cap on actual bytes");
        set(new byte[0], 0, 404);
        fails(server, IOException.class);
        require(!opened && disconnected, "reject HTTP error");
        set(new byte[16], -1, 200);
        Thread.currentThread().interrupt();
        fails(server, InterruptedIOException.class);
        require(Thread.interrupted() && disconnected, "interrupt cancels reading");
        System.out.println("OK — artwork sizing, byte cap, HTTP failure and cancellation.");
    }

    private static void set(byte[] payload, long length, int response) {
        body = payload;
        declared = length;
        status = response;
        opened = disconnected = false;
    }

    private static void fails(Navidrome server, Class<? extends IOException> expected) throws Exception {
        try {
            ArtworkDownload.read(server, "a+b/c", 256);
            throw new AssertionError("Unexpected success");
        } catch (IOException error) {
            require(expected.isInstance(error), expected.getName());
        }
    }

    private static void require(boolean valid, String label) {
        if (!valid) throw new AssertionError(label);
    }
}
