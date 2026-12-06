package es.mmusic.android;

import java.io.IOException;
import java.io.InputStream;
import java.io.InterruptedIOException;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URI;
import java.net.URISyntaxException;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Deque;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.PriorityQueue;
import javax.xml.parsers.ParserConfigurationException;
import javax.xml.parsers.SAXParserFactory;
import org.xml.sax.Attributes;
import org.xml.sax.SAXException;
import org.xml.sax.XMLReader;
import org.xml.sax.ext.DefaultHandler2;

final class Navidrome {
    static final int ALBUM_PAGE = 60;
    static final int DISCOVERY_SIZE = 40;
    // Far above any real library response, low enough that a hostile or broken server cannot exhaust memory.
    static final int MAX_RESPONSE_BYTES = 32 * 1_024 * 1_024;
    static final int MAX_RESPONSE_ITEMS = 50_000;
    private static final String TOO_LARGE = "La respuesta del servidor es demasiado grande.";
    // Enough pages for very large libraries even when the server caps each page at 100 songs.
    private static final int RANK_MAX_PAGES = 1_000;
    private static final int RANK_PAGE = 250;
    static final int RANK_LIMIT = 50;
    private static final SecureRandom RANDOM = new SecureRandom();
    private static final char[] HEX = "0123456789abcdef".toCharArray();
    private static final Comparator<Item> BY_PLAYS = Comparator
            .comparingLong((Item item) -> item.plays).reversed().thenComparing(item -> item.id);
    final String server;
    final String user;
    final String identity;
    private final String password;
    private final RequestCancellation cancellation;
    private volatile boolean formPostRejected;

    enum Kind { ALBUM, ARTIST, SONG, PLAYLIST, GENRE }

    enum AlbumOrder {
        TITLE("Por título", "alphabeticalByName"),
        ARTIST("Por artista", "alphabeticalByArtist"),
        NEWEST("Novedades", "newest"),
        RECENT("Oídos recientemente", "recent"),
        FREQUENT("Más oídos", "frequent");

        final String label, apiValue;

        AlbumOrder(String label, String apiValue) {
            this.label = label;
            this.apiValue = apiValue;
        }

        static AlbumOrder read(String value) {
            if (value != null) {
                try {
                    return valueOf(value);
                } catch (IllegalArgumentException ignored) {
                    // Older navigation state did not store an order.
                }
            }
            return TITLE;
        }
    }

    static final class Item {
        final Kind kind;
        final String id, name, artist, album, cover, owner, artistId, albumId;
        final int count, year, seconds, disc, track;
        final long plays;
        final boolean readOnly;
        boolean starred;

        Item(Kind kind, Attributes a) {
            this.kind = kind;
            id = value(a, "id");
            String title = a.getValue(kind == Kind.SONG ? "title" : "name");
            name = title == null || title.isEmpty() ? "Sin título" : title;
            artist = value(a, "artist");
            album = value(a, "album");
            artistId = value(a, "artistId");
            albumId = value(a, "albumId");
            cover = value(a, "coverArt");
            owner = kind == Kind.PLAYLIST ? value(a, "owner") : "";
            readOnly = kind == Kind.PLAYLIST && Boolean.parseBoolean(value(a, "readonly"));
            count = (int) number(a, kind == Kind.ARTIST ? "albumCount" : "songCount");
            year = (int) number(a, "year");
            seconds = (int) number(a, "duration");
            disc = (int) number(a, "discNumber");
            track = (int) number(a, "track");
            plays = number(a, "playCount");
            starred = !value(a, "starred").isEmpty();
        }

        Item(String id, String name, String artist, String cover) {
            kind = Kind.ALBUM;
            this.id = id;
            this.name = name;
            this.artist = artist;
            this.cover = cover;
            album = owner = artistId = albumId = "";
            count = year = seconds = disc = track = 0;
            plays = 0;
            readOnly = false;
        }

        Item(QueueStore.Track stored) {
            this(Kind.SONG, stored, 0, 0, stored.seconds());
            starred = false;
        }

        Item(Kind kind, QueueStore.Track stored, int count, int year, int seconds) {
            this(kind, stored, count, year, seconds, 0, true);
        }

        Item(Kind kind, QueueStore.Track stored, int count, int year, int seconds, long plays, boolean starred) {
            this.kind = kind;
            id = stored.id();
            name = stored.title();
            artist = stored.artist();
            album = stored.album();
            cover = stored.cover();
            artistId = stored.artistId();
            albumId = stored.albumId();
            owner = "";
            this.count = count;
            this.year = year;
            this.seconds = seconds;
            disc = track = 0;
            this.plays = plays;
            readOnly = false;
            this.starred = starred;
        }

        Item(String genre, int songCount) {
            kind = Kind.GENRE;
            id = name = genre;
            count = songCount;
            artist = album = cover = owner = artistId = albumId = "";
            year = seconds = disc = track = 0;
            plays = 0;
            readOnly = false;
        }

        int discNumber() { return Math.max(1, disc); }
    }

    static class ApiException extends IOException {
        private static final long serialVersionUID = 1L;

        ApiException(String message) { super(message); }
        ApiException(String message, Throwable cause) { super(message, cause); }
    }

    record ArtistGroup(String name, int position) {}

    static final class Result {
        Item parent;
        SongLyrics lyrics = SongLyrics.EMPTY;
        int rankingRows;
        String firstRankingRow;
        final ArrayList<Item> items = new ArrayList<>();
        final ArrayList<ArtistGroup> artistGroups = new ArrayList<>();
    }

    Navidrome(String server, String user, String password) {
        this.server = normalize(server);
        this.user = user.trim();
        this.password = password;
        cancellation = null;
        if (this.user.isEmpty() || password.isEmpty()) {
            throw new IllegalArgumentException("Introduce el usuario y la contraseña.");
        }
        identity = digest("SHA-256", this.server + "\n" + this.user);
    }

    private Navidrome(Navidrome account, RequestCancellation cancellation) {
        server = account.server;
        user = account.user;
        identity = account.identity;
        password = account.password;
        this.cancellation = cancellation;
    }

    Navidrome cancellable(RequestCancellation scope) {
        return new Navidrome(this, scope);
    }

    private static String normalize(String input) {
        try {
            URI uri = new URI(asciiHost(input.trim())).parseServerAuthority();
            if (("https".equalsIgnoreCase(uri.getScheme()) || "http".equalsIgnoreCase(uri.getScheme()))
                    && uri.getHost() != null && uri.getRawUserInfo() == null
                    && uri.getRawQuery() == null && uri.getRawFragment() == null
                    && uri.getPort() <= 65535 && uri.getPort() != 0) {
                // Scheme and host are case-insensitive: write them in lower case so that the same server
                // typed another way keeps the same account identity (and its queue and history).
                String ascii = uri.toASCIIString();
                int pathStart = ascii.indexOf("//") + 2 + uri.getRawAuthority().length();
                String address = uri.getScheme().toLowerCase(Locale.ROOT) + "://"
                        + uri.getHost().toLowerCase(Locale.ROOT) + (uri.getPort() == -1 ? "" : ":" + uri.getPort())
                        + ascii.substring(pathStart).replaceFirst("/+$", "");
                return address.replaceFirst("(?i)/rest$", "");
            }
        } catch (URISyntaxException ignored) {
        }
        throw new IllegalArgumentException("Introduce una URL válida con https:// o http://.");
    }

    /** Writes an internationalized host such as música.example in its punycode form, which URI accepts. */
    private static String asciiHost(String url) {
        java.util.regex.Matcher parts = java.util.regex.Pattern
                .compile("([A-Za-z][A-Za-z0-9+.-]*://)([^/?#@:\\[\\]]+)(.*)", java.util.regex.Pattern.DOTALL)
                .matcher(url);
        if (!parts.matches() || parts.group(2).chars().allMatch(c -> c < 128)) return url;
        try {
            return parts.group(1) + java.net.IDN.toASCII(parts.group(2)) + parts.group(3);
        } catch (IllegalArgumentException invalid) {
            return url;
        }
    }

    void ping() throws IOException {
        request("ping", "");
    }

    List<Item> albums(AlbumOrder order, int offset) throws IOException {
        return request("getAlbumList2", "albumList2", "type", order.apiValue,
                "size", "" + ALBUM_PAGE, "offset", "" + offset).items;
    }

    Result artists() throws IOException {
        return request("getArtists", "artists");
    }

    Result artist(String id) throws IOException {
        return request("getArtist", "artist", "id", id);
    }

    Result album(String id) throws IOException {
        Result result = request("getAlbum", "album", "id", id);
        // Stable ordering preserves the server's sequence when track tags are absent.
        result.items.sort(Comparator.comparingInt(Item::discNumber)
                .thenComparingInt(song -> song.track > 0 ? song.track : Integer.MAX_VALUE));
        return result;
    }

    List<Item> playlists() throws IOException {
        return request("getPlaylists", "playlists").items;
    }

    List<Item> editablePlaylists() throws IOException {
        List<Item> candidates = playlists();
        candidates.removeIf(item -> item.kind != Kind.PLAYLIST || item.readOnly
                || !item.owner.isEmpty() && !user.equalsIgnoreCase(item.owner));
        return candidates;
    }

    void addToPlaylist(String playlistId, String songId) throws IOException {
        request("updatePlaylist", "", "playlistId", playlistId, "songIdToAdd", songId);
    }

    void createPlaylist(String name, String songId) throws IOException {
        request("createPlaylist", "", "name", name, "songId", songId);
    }

    Result createPlaylist(String name, List<String> songIds) throws IOException {
        StringBuilder form = parameters(true, "name", name);
        for (String id : songIds) form.append("&songId=").append(encode(id));
        return exchange(restPath("createPlaylist"), "playlist", false,
                form.toString().getBytes(StandardCharsets.UTF_8), false);
    }

    Result playlist(String id) throws IOException {
        return request("getPlaylist", "playlist", "id", id);
    }

    Item song(String id) throws IOException {
        Item track = request("getSong", "song", "id", id).parent;
        if (track == null || !id.equals(track.id)) throw new ApiException("Navidrome no devolvió la canción solicitada.");
        return track;
    }

    SongLyrics lyrics(String id) throws IOException {
        return request("getLyricsBySongId", "lyricsList", "id", id).lyrics;
    }

    List<Item> genres() throws IOException {
        return request("getGenres", "genres").items;
    }

    List<Item> randomSongs(String genre) throws IOException {
        Result result = genre.isEmpty()
                ? request("getRandomSongs", "randomSongs", "size", Integer.toString(DISCOVERY_SIZE))
                : request("getRandomSongs", "randomSongs", "size", Integer.toString(DISCOVERY_SIZE), "genre", genre);
        return result.items;
    }

    List<Item> similarSongs(String artistId) throws IOException {
        List<Item> results = request("getSimilarSongs2", "similarSongs2", "id", artistId,
                "count", Integer.toString(DISCOVERY_SIZE)).items;
        HashSet<String> seen = new HashSet<>();
        results.removeIf(item -> item.kind != Kind.SONG || !seen.add(item.id));
        if (results.size() > DISCOVERY_SIZE) results.subList(DISCOVERY_SIZE, results.size()).clear();
        return results;
    }

    List<Item> favorites() throws IOException {
        return request("getStarred2", "starred2").items;
    }

    List<Item> search(String query, Kind kind, int offset, int count) throws IOException {
        return request("search3", "searchResult3", "query", query,
                "artistCount", Integer.toString(kind == null || kind == Kind.ARTIST ? count : 0),
                "albumCount", Integer.toString(kind == null || kind == Kind.ALBUM ? count : 0),
                "songCount", Integer.toString(kind == null || kind == Kind.SONG ? count : 0),
                "artistOffset", Integer.toString(kind == Kind.ARTIST ? offset : 0),
                "albumOffset", Integer.toString(kind == Kind.ALBUM ? offset : 0),
                "songOffset", Integer.toString(kind == Kind.SONG ? offset : 0)).items;
    }

    List<Item> mostPlayed() throws IOException {
        PriorityQueue<Item> best = new PriorityQueue<>(RANK_LIMIT, BY_PLAYS.reversed());
        String previousFirst = null;
        for (int offset = 0, pages = 0; pages < RANK_MAX_PAGES; pages++) {
            Result page = request("search3", "searchResult3", true, "query", "",
                    "artistCount", "0", "albumCount", "0", "songCount", "" + RANK_PAGE,
                    "songOffset", "" + offset);
            if (page.rankingRows == 0) break;
            // A server that ignores songOffset keeps answering with the same page.
            if (page.firstRankingRow != null && !page.firstRankingRow.isEmpty()
                    && page.firstRankingRow.equals(previousFirst)) break;
            previousFirst = page.firstRankingRow;
            for (Item item : page.items) {
                if (best.size() < RANK_LIMIT) {
                    best.add(item);
                } else if (BY_PLAYS.compare(item, best.peek()) < 0) {
                    best.remove();
                    best.add(item);
                }
            }
            offset += page.rankingRows;
        }
        ArrayList<Item> ranked = new ArrayList<>(best);
        ranked.sort(BY_PLAYS);
        return ranked;
    }

    void star(Kind kind, String id, boolean enabled) throws IOException {
        String parameter = switch (kind) {
            case SONG -> "id";
            case ALBUM -> "albumId";
            case ARTIST -> "artistId";
            default -> throw new IllegalArgumentException("Invalid favorite type");
        };
        request(enabled ? "star" : "unstar", "", parameter, id);
    }

    void scrobble(String id, long time) throws IOException {
        request("scrobble", "", "id", id, "time", "" + time, "submission", "true");
    }

    String stream(String id, int maxBitRate) {
        if (maxBitRate > 0) {
            return endpoint("stream", false, "id", id, "maxBitRate", Integer.toString(maxBitRate));
        }
        return endpoint("stream", false, "id", id);
    }

    String cover(String id, int size) {
        return endpoint("getCoverArt", false, "id", id, "size", "" + size);
    }

    String endpoint(String method, boolean xml, String... pairs) {
        return restPath(method) + "?" + parameters(xml, pairs);
    }

    private String restPath(String method) {
        return server + "/rest/" + method + ".view";
    }

    private StringBuilder parameters(boolean xml, String... pairs) {
        byte[] nonce = new byte[12];
        RANDOM.nextBytes(nonce);
        String salt = hex(nonce);
        String token = digest("MD5", password + salt);
        StringBuilder form = new StringBuilder("u=").append(encode(user)).append("&s=").append(salt)
                .append("&t=").append(token).append("&v=1.16.1&c=MMusic");
        if (xml) form.append("&f=xml");
        for (int i = 0; i < pairs.length; i += 2) {
            form.append('&').append(pairs[i]).append('=').append(encode(pairs[i + 1]));
        }
        return form;
    }

    static HttpURLConnection connect(String address) throws IOException {
        HttpURLConnection connection = (HttpURLConnection) URI.create(address).toURL().openConnection();
        connection.setConnectTimeout(8_000);
        connection.setReadTimeout(12_000);
        connection.setInstanceFollowRedirects(false);
        return connection;
    }

    private Result request(String method, String section, String... pairs) throws IOException {
        return request(method, section, false, pairs);
    }

    private Result request(String method, String section, boolean rankedOnly, String... pairs) throws IOException {
        // The credentials go in a form body, so proxy and server access logs, which record the request line,
        // never get a reusable salt and token. A server that refuses POST gets the classic GET from then on.
        if (!formPostRejected) {
            try {
                return exchange(restPath(method), section, rankedOnly,
                        parameters(true, pairs).toString().getBytes(StandardCharsets.UTF_8), true);
            } catch (PostRejected rejected) {
                formPostRejected = true;
            }
        }
        return exchange(endpoint(method, true, pairs), section, rankedOnly, null, true);
    }

    /** HTTP 405 to a form POST: the server only takes the API by GET. */
    private static final class PostRejected extends ApiException {
        private static final long serialVersionUID = 1L;

        PostRejected() {
            super("El servidor respondió con HTTP 405.");
        }
    }

    private Result exchange(String address, String section, boolean rankedOnly, byte[] form,
                            boolean requireSection) throws IOException {
        checkRequest();
        HttpURLConnection connection = connect(address);
        try {
            if (cancellation != null) cancellation.attach(connection);
            checkRequest();
            if (form != null) {
                connection.setRequestMethod("POST");
                connection.setDoOutput(true);
                connection.setRequestProperty("Content-Type", "application/x-www-form-urlencoded");
                connection.setFixedLengthStreamingMode(form.length);
                try (OutputStream output = connection.getOutputStream()) {
                    output.write(form);
                }
            }
            int status = connection.getResponseCode();
            checkRequest();
            if (status < 200 || status >= 300) {
                if (form != null && status == HttpURLConnection.HTTP_BAD_METHOD) throw new PostRejected();
                if (status >= 300 && status < 400) {
                    throw new ApiException("El servidor redirige la petición. Usa su URL final.");
                }
                throw new ApiException("El servidor respondió con HTTP " + status + ".");
            }
            try (InputStream input = connection.getInputStream()) {
                Result result = parse(input, section, rankedOnly, requireSection);
                checkRequest();
                return result;
            }
        } finally {
            if (cancellation != null) cancellation.release(connection);
            connection.disconnect();
        }
    }

    private void checkRequest() throws InterruptedIOException {
        if (cancellation != null) cancellation.check();
        else if (Thread.currentThread().isInterrupted()) throw new InterruptedIOException();
    }

    static Result parse(InputStream input, String section) throws IOException {
        return parse(input, section, false, true);
    }

    private static Result parse(InputStream input, String section, boolean rankedOnly,
                                boolean requireSection) throws IOException {
        Response handler = new Response(section, rankedOnly);
        try {
            SAXParserFactory factory = SAXParserFactory.newInstance();
            factory.setNamespaceAware(true);
            XMLReader reader = factory.newSAXParser().getXMLReader();
            reader.setFeature("http://xml.org/sax/features/external-general-entities", false);
            reader.setFeature("http://xml.org/sax/features/external-parameter-entities", false);
            reader.setProperty("http://xml.org/sax/properties/lexical-handler", handler);
            reader.setContentHandler(handler);
            reader.setErrorHandler(handler);
            reader.parse(new org.xml.sax.InputSource(new Bounded(input)));
        } catch (SAXException e) {
            // Android's SAXException keeps the wrapped exception in getException(), not in getCause().
            Throwable inner = e.getException() != null ? e.getException() : e.getCause();
            if (inner instanceof IOException) throw (IOException) inner;
            throw new ApiException("La respuesta del servidor no tiene el formato Subsonic.", e);
        } catch (ParserConfigurationException e) {
            throw new ApiException("No se pudo leer la respuesta del servidor.", e);
        }
        if (!"ok".equals(handler.status)) {
            String message = handler.error;
            if (message.isEmpty()) message = "La respuesta del servidor no tiene el formato Subsonic.";
            throw new ApiException(message);
        }
        if (requireSection && !section.isEmpty() && !handler.found) {
            throw new ApiException("Faltan datos en la respuesta del servidor.");
        }
        return handler.result;
    }

    private static final class Bounded extends java.io.FilterInputStream {
        private long remaining = MAX_RESPONSE_BYTES;

        Bounded(InputStream input) {
            super(input);
        }

        @Override public int read() throws IOException {
            int value = super.read();
            if (value >= 0) consume(1);
            return value;
        }

        @Override public int read(byte[] buffer, int offset, int length) throws IOException {
            int count = super.read(buffer, offset, length);
            if (count > 0) consume(count);
            return count;
        }

        private void consume(int count) throws ApiException {
            remaining -= count;
            if (remaining < 0) throw new ApiException(TOO_LARGE);
        }
    }

    private static final class Response extends DefaultHandler2 {
        final Result result = new Result();
        final String section;
        final boolean rankedOnly;
        final SongLyrics.Xml lyrics;
        final Deque<String> path = new ArrayDeque<>();
        String status = "", error = "";
        String artistGroup;
        StringBuilder genreName;
        int genreSongs;
        boolean found, newArtistGroup;

        Response(String section, boolean rankedOnly) {
            this.section = section;
            this.rankedOnly = rankedOnly;
            lyrics = "lyricsList".equals(section) ? new SongLyrics.Xml() : null;
        }

        @Override public void startDTD(String name, String publicId, String systemId) throws SAXException {
            throw new SAXException("DTD");
        }

        @Override public void startElement(String uri, String name, String qName, Attributes a)
                throws SAXException {
            if (Thread.currentThread().isInterrupted()) {
                throw new SAXException(new InterruptedIOException());
            }
            int depth = path.size();
            if (lyrics != null) lyrics.start(name, depth, path.peek(), a);
            if (depth == 0 && name.equals("subsonic-response")) status = value(a, "status");
            if (depth == 1 && name.equals("error")) {
                String code = value(a, "code");
                error = switch (code) {
                    case "40" -> "El usuario o la contraseña son incorrectos.";
                    case "50" -> "Tu usuario no tiene permiso para esta operación.";
                    default -> "Navidrome devolvió un error" + (code.matches("[0-9]+") ? " (" + code + ")." : ".");
                };
            }
            Kind kind = switch (name) {
                case "album" -> Kind.ALBUM;
                case "artist" -> Kind.ARTIST;
                case "song" -> Kind.SONG;
                case "playlist" -> Kind.PLAYLIST;
                case "entry" -> section.equals("playlist") && !Boolean.parseBoolean(value(a, "isVideo"))
                        && !Boolean.parseBoolean(value(a, "isDir")) ? Kind.SONG : null;
                default -> null;
            };
            if (depth == 1 && name.equals(section)) {
                found = true;
                if (kind != null) result.parent = new Item(kind, a);
            }
            if ("artists".equals(section) && depth == 2 && section.equals(path.peek()) && "index".equals(name)) {
                artistGroup = value(a, "name");
                newArtistGroup = true;
            }
            if ("genres".equals(section) && depth == 2 && section.equals(path.peek()) && "genre".equals(name)) {
                genreName = new StringBuilder();
                genreSongs = (int) number(a, "songCount");
            }
            boolean groupedArtist = depth == 3 && artistGroup != null && "index".equals(path.peek());
            boolean include = !rankedOnly;
            if (rankedOnly && kind == Kind.SONG && depth == 2 && section.equals(path.peek())) {
                // The next offset includes unplayed tracks even though they never enter the ranking.
                if (result.rankingRows++ == 0) result.firstRankingRow = value(a, "id");
                include = number(a, "playCount") > 0;
            }
            if (include && kind != null && !value(a, "id").isEmpty()
                    && (depth == 2 && section.equals(path.peek()) || groupedArtist)) {
                if (!section.equals("artists") || kind == Kind.ARTIST) {
                    if (groupedArtist && newArtistGroup) {
                        result.artistGroups.add(new ArtistGroup(artistGroup.isEmpty() ? "#" : artistGroup,
                                result.items.size()));
                        newArtistGroup = false;
                    }
                    if (result.items.size() >= MAX_RESPONSE_ITEMS) throw new SAXException(new ApiException(TOO_LARGE));
                    result.items.add(new Item(kind, a));
                }
            }
            path.push(name);
        }

        @Override public void characters(char[] chars, int start, int length) {
            if (lyrics != null) lyrics.characters(chars, start, length, path.size());
            if (genreName != null && path.size() == 3) genreName.append(chars, start, length);
        }

        @Override public void endElement(String uri, String name, String qName) throws SAXException {
            if (lyrics != null) {
                lyrics.end(name, path.size());
                if (path.size() == 2 && name.equals(section)) result.lyrics = lyrics.result();
            }
            if (artistGroup != null && path.size() == 3 && "index".equals(name)) artistGroup = null;
            if (genreName != null && path.size() == 3 && "genre".equals(name)) {
                String genre = genreName.toString().trim();
                if (!genre.isEmpty() && genreSongs > 0) {
                    // Genres are bounded like every other list, so a hostile response cannot fill memory.
                    if (result.items.size() >= MAX_RESPONSE_ITEMS) throw new SAXException(new ApiException(TOO_LARGE));
                    result.items.add(new Item(genre, genreSongs));
                }
                genreName = null;
            }
            path.pop();
        }
    }

    private static String encode(String text) {
        try {
            return URLEncoder.encode(text, "UTF-8");
        } catch (java.io.UnsupportedEncodingException e) {
            throw new AssertionError(e);
        }
    }

    static String digest(String algorithm, String value) {
        try {
            return hex(MessageDigest.getInstance(algorithm).digest(value.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new AssertionError(e);
        }
    }

    private static String hex(byte[] bytes) {
        char[] result = new char[bytes.length * 2];
        for (int i = 0; i < bytes.length; i++) {
            result[i * 2] = HEX[(bytes[i] & 255) >>> 4];
            result[i * 2 + 1] = HEX[bytes[i] & 15];
        }
        return new String(result);
    }

    private static String value(Attributes a, String name) {
        String data = a.getValue(name);
        return data == null ? "" : data;
    }

    private static long number(Attributes a, String name) {
        try {
            return Long.parseLong(value(a, name));
        } catch (NumberFormatException ignored) {
            return 0;
        }
    }
}
