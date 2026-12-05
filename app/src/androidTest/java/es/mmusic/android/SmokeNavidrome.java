package es.mmusic.android;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.URLDecoder;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

final class SmokeNavidrome implements AutoCloseable {
    static final String USER = "mmusic-test";
    static final String PASSWORD = "local-test";
    static final String ALBUM = "Álbum de prueba";
    static final String COVER_ID = "cover-one";
    static final String FIRST = "Primera pista";
    static final String FAVORITE = "Pista favorita";
    static final String SEARCH_TERM = "prueba";
    static final String FIRST_ID = "track-one";
    static final String SECOND_ID = "track-two";
    static final String FAVORITE_ID = "track-favorite";
    static final int ALBUM_TRACKS = 80;
    private static final byte[] AUDIO = audio();

    private final ServerSocket listener;
    private final Thread worker;
    private volatile List<String> savedSongs = java.util.Collections.emptyList();
    private volatile int searchRequests;
    private volatile boolean favoriteRequestsUnavailable;
    private volatile boolean rankingUnavailable;
    private volatile int rankingRequests;
    private volatile long shortWaitSentAt;
    private volatile long successfulRetryAt;
    private volatile int firstTrackRate;
    private int firstTrackRequests;

    SmokeNavidrome() throws IOException {
        listener = new ServerSocket(0, 0, InetAddress.getByName("127.0.0.1"));
        worker = new Thread(this::serve, "mmusic-test-server");
        worker.setDaemon(true);
        worker.start();
    }

    String url() { return "http://127.0.0.1:" + listener.getLocalPort(); }

    private void serve() {
        while (!listener.isClosed()) {
            try (Socket client = listener.accept()) {
                client.setSoTimeout(3_000);
                respond(client.getInputStream(), client.getOutputStream());
            } catch (IOException ignored) {
                // A cancelled request closes the socket; the next request can still be accepted.
            }
        }
    }

    List<String> savedSongs() { return savedSongs; }

    int searchRequests() { return searchRequests; }

    void makeFavoritesUnavailable() { favoriteRequestsUnavailable = true; }

    void makeRankingUnavailable() { rankingUnavailable = true; }

    int rankingRequests() { return rankingRequests; }

    long shortWaitNanos() { return successfulRetryAt - shortWaitSentAt; }

    int firstTrackRate() { return firstTrackRate; }

    private void respond(InputStream input, OutputStream output) throws IOException {
        BufferedReader reader = new BufferedReader(new InputStreamReader(input, StandardCharsets.US_ASCII));
        String header = reader.readLine();
        if (header == null) return;
        String[] request = header.split(" ", 3);
        if (request.length != 3 || !(request[0].equals("GET") || request[0].equals("POST"))) {
            write(output, "400 Bad Request", "text/plain", "", new byte[0], 0);
            return;
        }
        String range = null;
        int contentLength = 0;
        for (String line; (line = reader.readLine()) != null && !line.isEmpty(); ) {
            if (line.regionMatches(true, 0, "Range: ", 0, 7)) range = line.substring(7);
            if (line.regionMatches(true, 0, "Content-Length: ", 0, 16)) {
                contentLength = Integer.parseInt(line.substring(16));
            }
        }
        String[] target = request[1].split("\\?", 2);
        String encoded = target.length == 2 ? target[1] : "";
        if (request[0].equals("POST")) {
            if (contentLength < 1 || contentLength > 16_384) {
                write(output, "400 Bad Request", "text/plain", "", new byte[0], 0);
                return;
            }
            StringBuilder form = new StringBuilder(contentLength);
            for (int i = 0; i < contentLength; i++) {
                int next = reader.read();
                if (next < 0) return;
                form.append((char) next);
            }
            encoded = form.toString();
        }
        Map<String, String> params = parameters(encoded);
        String salt = params.get("s");
        boolean authenticated = USER.equals(params.get("u")) && salt != null
                && Navidrome.digest("MD5", PASSWORD + salt).equals(params.get("t"));
        if (!authenticated) {
            sendXml(output, "<error code='40'/>", false);
        } else if (target[0].equals("/rest/stream.view") && supportedTrack(params.get("id"))) {
            sendStream(output, params.get("id"), range, params.getOrDefault("maxBitRate", "0"));
        } else if (target[0].equals("/rest/getStarred2.view") && favoriteRequestsUnavailable) {
            write(output, "503 Service Unavailable", "text/plain", "", new byte[0], 0);
        } else if (target[0].equals("/rest/search3.view") && "".equals(params.get("query"))) {
            rankingRequests++;
            if (rankingUnavailable) {
                write(output, "503 Service Unavailable", "text/plain", "", new byte[0], 0);
            } else {
                String ranked = "0".equals(params.get("songOffset"))
                        ? "<song id='" + FIRST_ID + "' title='Canción del ranking' playCount='12'/>" : "";
                sendXml(output, "<searchResult3>" + ranked + "</searchResult3>", true);
            }
        } else if (target[0].equals("/rest/search3.view") && SEARCH_TERM.equals(params.get("query"))) {
            searchRequests++;
            sendXml(output, "<searchResult3><album id='album-one' name='" + ALBUM
                    + "' artist='Artista de prueba'/></searchResult3>", true);
        } else if (target[0].equals("/rest/createPlaylist.view") && request[0].equals("POST")
                && "Cola de prueba".equals(params.get("name"))) {
            List<String> ids = new ArrayList<>();
            StringBuilder playlist = new StringBuilder("<playlist id='new-list' name='Cola de prueba' songCount='2'>");
            for (String pair : encoded.split("&")) {
                if (!pair.startsWith("songId=")) continue;
                String id = URLDecoder.decode(pair.substring(7), "UTF-8");
                if (!supportedTrack(id)) continue;
                ids.add(id);
                String title = FAVORITE_ID.equals(id) ? FAVORITE : "Otra favorita";
                playlist.append("<entry id='").append(id).append("' title='").append(title).append("'/>");
            }
            savedSongs = ids;
            sendXml(output, playlist.append("</playlist>").toString(), true);
        } else {
            String xml = response(target[0], params.get("id"));
            sendXml(output, xml == null ? "<error code='70'/>" : xml, xml != null);
        }
    }

    private static String response(String method, String id) {
        return switch (method) {
            case "/rest/ping.view", "/rest/scrobble.view" -> "";
            case "/rest/getAlbumList2.view" -> "<albumList2><album id='album-one' name='" + ALBUM
                    + "' artist='Artista de prueba' songCount='" + ALBUM_TRACKS + "'/></albumList2>";
            case "/rest/getAlbum.view" -> "album-one".equals(id) ? album() : null;
            case "/rest/getArtist.view" -> "artist-one".equals(id)
                    ? "<artist id='artist-one' name='Artista de prueba' albumCount='1'><album id='album-one' name='"
                    + ALBUM + "' artist='Artista de prueba' year='2021' songCount='" + ALBUM_TRACKS + "' coverArt='" + COVER_ID
                    + "'/></artist>" : null;
            case "/rest/getStarred2.view" -> "<starred2>" + song(FAVORITE_ID, FAVORITE, 1, true)
                    + song(SECOND_ID, "Otra favorita", 2, true)
                    + "<album id='album-one' name='" + ALBUM + "' artist='Artista de prueba' starred='2026-01-01'/>"
                    + "<artist id='artist-one' name='Artista de prueba' starred='2026-01-01'/></starred2>";
            default -> null;
        };
    }

    private static String album() {
        StringBuilder album = new StringBuilder("<album id='album-one' name='").append(ALBUM)
                .append("' artist='Artista de prueba' artistId='artist-one' songCount='").append(ALBUM_TRACKS).append("'>")
                .append(song(FIRST_ID, FIRST, 1, false)).append(song(SECOND_ID, "Segunda pista", 2, false));
        for (int track = 3; track <= ALBUM_TRACKS; track++) {
            album.append(song("track-extra-" + track, "Pista " + track, track, false));
        }
        return album.append("</album>").toString();
    }

    private static String song(String id, String title, int track, boolean starred) {
        return "<song id='" + id + "' title='" + title + "' artist='Artista de prueba' artistId='artist-one' album='"
                + ALBUM + "' albumId='album-one' duration='20' track='"
                + track + "'" + (starred ? " starred='2026-01-01T00:00:00Z'" : "") + "/>";
    }

    private static boolean supportedTrack(String id) {
        return FIRST_ID.equals(id) || SECOND_ID.equals(id) || FAVORITE_ID.equals(id);
    }

    private static Map<String, String> parameters(String query) throws IOException {
        Map<String, String> result = new HashMap<>();
        for (String pair : query.split("&")) {
            String[] field = pair.split("=", 2);
            if (field.length == 2) result.put(field[0], URLDecoder.decode(field[1], "UTF-8"));
        }
        return result;
    }

    private static void sendXml(OutputStream output, String xml, boolean ok) throws IOException {
        byte[] response = ("<subsonic-response status='" + (ok ? "ok" : "failed") + "'>"
                + xml + "</subsonic-response>").getBytes(StandardCharsets.UTF_8);
        write(output, "200 OK", "text/xml; charset=utf-8", "", response, 0);
    }

    private void sendStream(OutputStream output, String id, String range, String bitRate) throws IOException {
        if (FIRST_ID.equals(id)) {
            firstTrackRequests++;
            if (firstTrackRequests == 1) {
                write(output, "429 Too Many Requests", "text/plain", "Retry-After: 120\r\n", new byte[0], 0);
                return;
            }
            if (firstTrackRequests == 2) {
                shortWaitSentAt = System.nanoTime();
                write(output, "503 Service Unavailable", "text/plain", "retry-after: 2\r\n", new byte[0], 0);
                return;
            }
            if (firstTrackRequests == 3) successfulRetryAt = System.nanoTime();
            firstTrackRate = Integer.parseInt(bitRate);
        }
        sendAudio(output, range);
    }

    private static void sendAudio(OutputStream output, String range) throws IOException {
        if (range == null) {
            write(output, "200 OK", "audio/wav", "Accept-Ranges: bytes\r\n", AUDIO, 0);
            return;
        }
        int from = -1;
        if (range.startsWith("bytes=") && range.endsWith("-")) {
            try {
                from = Integer.parseInt(range.substring(6, range.length() - 1));
            } catch (NumberFormatException ignored) {
                // ExoPlayer uses an open-ended range; other requests are rejected below.
            }
        }
        if (from < 0 || from >= AUDIO.length) {
            write(output, "416 Range Not Satisfiable", "audio/wav",
                    "Content-Range: bytes */" + AUDIO.length + "\r\n", new byte[0], 0);
            return;
        }
        write(output, "206 Partial Content", "audio/wav",
                "Content-Range: bytes " + from + "-" + (AUDIO.length - 1) + "/" + AUDIO.length + "\r\n", AUDIO, from);
    }

    private static void write(OutputStream output, String status, String type, String extraHeaders, byte[] bytes, int from)
            throws IOException {
        int length = bytes.length - from;
        String header = "HTTP/1.1 " + status + "\r\nConnection: close\r\nContent-Type: " + type
                + "\r\nContent-Length: " + length + "\r\n" + extraHeaders + "\r\n";
        output.write(header.getBytes(StandardCharsets.US_ASCII));
        output.write(bytes, from, length);
    }

    private static byte[] audio() {
        int sampleRate = 16_000;
        int bytes = sampleRate * 20 * 2;
        ByteBuffer wave = ByteBuffer.allocate(44 + bytes).order(ByteOrder.LITTLE_ENDIAN);
        wave.put("RIFF".getBytes(StandardCharsets.US_ASCII)).putInt(bytes + 36);
        wave.put("WAVEfmt ".getBytes(StandardCharsets.US_ASCII)).putInt(16);
        wave.putShort((short) 1).putShort((short) 1).putInt(sampleRate).putInt(sampleRate * 2);
        wave.putShort((short) 2).putShort((short) 16);
        wave.put("data".getBytes(StandardCharsets.US_ASCII)).putInt(bytes);
        return wave.array();
    }

    @Override public void close() throws IOException {
        listener.close();
        try {
            worker.join(3_000);
        } catch (InterruptedException stopped) {
            Thread.currentThread().interrupt();
        }
    }
}
