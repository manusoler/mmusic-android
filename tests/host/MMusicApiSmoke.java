package es.mmusic.android;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLDecoder;
import java.net.URLStreamHandler;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;

public final class MMusicApiSmoke {
    private static final List<Integer> OFFSETS = new ArrayList<>();
    private static volatile boolean ignoreOffset;
    private static volatile boolean rejectPost;
    private static int rejectedPosts;
    private static final List<String> METHODS = new ArrayList<>();
    private static final String SECRET = "señal & cifra";
    private static final String HEADER = "<subsonic-response xmlns='http://subsonic.org/restapi' status='ok'>";

    public static void main(String[] args) throws Exception {
        URL.setURLStreamHandlerFactory(protocol -> !"http".equals(protocol) ? null : new URLStreamHandler() {
            @Override protected HttpURLConnection openConnection(URL url) {
                return new HttpURLConnection(url) {
                    private final ByteArrayOutputStream postedForm = new ByteArrayOutputStream();
                    @Override public int getResponseCode() {
                        if (!rejectPost || !getRequestMethod().equals("POST")) return 200;
                        rejectedPosts++;
                        return HTTP_BAD_METHOD;
                    }
                    @Override public void connect() {}
                    @Override public void disconnect() {}
                    @Override public boolean usingProxy() { return false; }
                    @Override public ByteArrayOutputStream getOutputStream() {
                        require(getRequestMethod().equals("POST") && getDoOutput(), "API call is posted");
                        require("application/x-www-form-urlencoded".equals(getRequestProperty("Content-Type")),
                                "API call uses form encoding");
                        return postedForm;
                    }
                    @Override public ByteArrayInputStream getInputStream() throws IOException {
                        return bytes(answer(url, getRequestMethod().equals("POST")
                                ? postedForm.toString(StandardCharsets.UTF_8) : null));
                    }
                };
            }
        });

        Navidrome api = new Navidrome(" http://127.0.0.1:4533/music/rest/ ", " Mix + User ", SECRET);
        require(api.server.equals("http://127.0.0.1:4533/music"), "proxy prefix");
        require(api.identity.equals(new Navidrome(api.server, api.user, "new secret").identity), "stable identity");
        try {
            new Navidrome("http://name:pass@example.org", "user", "secret");
            throw new AssertionError("URL userinfo accepted");
        } catch (IllegalArgumentException expected) {}
        require(new Navidrome("https://Música.example.com:4533/nd/", "user", "secret").server
                .equals("https://xn--msica-7ua.example.com:4533/nd"), "internationalized host");
        require(new Navidrome("HTTP://Music.Example.COM:/Navidrome/Rest/", "user", "secret").server
                .equals("http://music.example.com/Navidrome"), "scheme and host in lower case, path kept");
        require(new Navidrome("http://[::1]:4533/", "user", "secret").server.equals("http://[::1]:4533"), "IPv6 host");
        api.ping();
        require(!api.stream("a/b+ c", 0).equals(api.stream("a/b+ c", 0)), "fresh salt");
        require(query(new URL(api.stream("a/b+ c", 0))).get("id").equals("a/b+ c"), "encoded track id");
        require(!query(new URL(api.stream("a/b+ c", 0))).containsKey("maxBitRate"), "automatic bitrate by default");
        for (int rate : new int[]{96, 128, 192}) {
            require(query(new URL(api.stream("a/b+ c", rate))).get("maxBitRate").equals(Integer.toString(rate)),
                    "selected bitrate " + rate);
        }

        Navidrome.Result artists = api.artists();
        require(artists.items.get(0).name.equals("Björk & friends"), "artist groups and XML entities");
        ArtistIndex index = new ArtistIndex(artists.artistGroups);
        require(java.util.Arrays.equals(index.sections(), new String[] {"B", "Ñ"})
                && index.firstPosition(1) == 2 && index.sectionAt(1) == 0 && index.sectionAt(2) == 1
                && index.headingAt(0).equals("B") && index.headingAt(1).isEmpty(),
                "artist index offsets ignore empty groups");
        require(api.artist("ar0").items.get(0).name.equals("Álbum"), "artist albums");
        for (Navidrome.AlbumOrder order : Navidrome.AlbumOrder.values()) {
            require(api.albums(order, 60).get(0).name.equals(order.apiValue), "album order and page");
        }
        require(Navidrome.AlbumOrder.read("") == Navidrome.AlbumOrder.TITLE, "legacy album navigation");
        Navidrome.Result albumResult = api.album("a0");
        List<Navidrome.Item> album = albumResult.items;
        require(albumResult.parent.artistId.equals("ar0") && album.get(0).albumId.equals("a0"), "browse link ids");
        require(album.get(0).id.equals("first") && album.get(1).id.equals("second")
                && album.get(2).id.equals("third"), "album disc and track order");
        AlbumDiscs discs = AlbumDiscs.from(album);
        require(discs.headerCount() == 2 && discs.headerAt(0).equals(new AlbumDiscs.Disc(1, 0, 2))
                && discs.headerAt(3).equals(new AlbumDiscs.Disc(2, 2, 3)),
                "disc headers use track slices and treat missing disc numbers as the first disc");
        require(discs.trackIndex(0) == -1 && discs.trackIndex(1) == 0 && discs.trackIndex(2) == 1
                && discs.trackIndex(3) == -1 && discs.trackIndex(4) == 2 && discs.headerAt(4) == null,
                "disc headers do not shift queue indices");
        AlbumDiscs single = AlbumDiscs.from(album.subList(0, 2));
        require(single.headerCount() == 0 && single.trackIndex(1) == 1, "single-disc album needs no headers");
        List<Navidrome.Item> favorites = api.favorites();
        Navidrome.Item formerFavorite = favorites.get(0);
        require(formerFavorite.starred, "favorite timestamp");
        Navidrome.Item current = api.song("s+3");
        require(current.starred && current.albumId.equals("a0") && current.artistId.equals("ar0"),
                "current track favorite state and links");
        SongLyrics timed = api.lyrics("s+3");
        require(timed.synced() && timed.lines().size() == 2 && timed.lines().get(0).text().equals("Brisa & luz")
                && timed.currentLine(899) == -1 && timed.currentLine(900) == 0
                && timed.currentLine(3_900) == 1, "timed verse selection, escaped text and positive offset");
        SongLyrics plain = api.lyrics("plain");
        require(!plain.synced() && plain.lines().size() == 2 && plain.lines().get(1).text().equals("Segunda línea"),
                "plain lyrics keep line order");
        require(api.lyrics("none").lines().isEmpty(), "empty lyrics response");
        require(api.lyrics("large").lines().get(0).text().length() == 32_000, "bounded lyric text");
        List<Navidrome.Item> starred = FavoriteItems.update(favorites, current, true);
        require(starred.size() == favorites.size() + 1 && starred.get(0) == current
                && starred.get(1) == formerFavorite && FavoriteItems.update(starred, current, true) == starred,
                "local favorites addition keeps order and ignores duplicates");
        List<Navidrome.Item> unstarred = FavoriteItems.update(starred, formerFavorite, false);
        require(unstarred.size() == starred.size() - 1 && unstarred.get(0) == current
                && unstarred.get(1).kind == Navidrome.Kind.ALBUM && unstarred.get(1).id.equals(formerFavorite.id)
                && FavoriteItems.update(unstarred, formerFavorite, false) == unstarred,
                "local favorites removal matches track ids only");
        Navidrome.Item favoriteAlbum = favorites.get(1);
        Navidrome.Item favoriteArtist = favorites.get(2);
        require(favoriteAlbum.starred && favoriteArtist.starred && favoriteArtist.kind == Navidrome.Kind.ARTIST,
                "starred albums and artists are parsed");
        require(FavoriteItems.update(favorites, favoriteAlbum, false).equals(List.of(formerFavorite, favoriteArtist))
                && FavoriteItems.update(favorites, favoriteArtist, false).equals(List.of(formerFavorite, favoriteAlbum)),
                "removing an album or artist leaves other kinds with the same ID");
        try {
            api.song("other");
            throw new AssertionError("incorrect song returned");
        } catch (Navidrome.ApiException expected) {}
        List<Navidrome.Item> genres = api.genres();
        require(genres.size() == 1 && genres.get(0).kind == Navidrome.Kind.GENRE
                && genres.get(0).name.equals("Rock & canción") && genres.get(0).count == 83, "genre names and counts");
        require(api.randomSongs("").get(0).name.equals("Todos"), "unfiltered random tracks");
        require(api.randomSongs(genres.get(0).id).get(0).name.equals("Rock & canción"), "filtered random tracks");
        List<Navidrome.Item> similar = api.similarSongs("artista + número/1");
        require(similar.size() == 40 && similar.get(0).id.equals("related-0")
                && similar.get(39).id.equals("related-39"), "related tracks preserve order, ignore duplicates and cap results");
        require(api.similarSongs("none").isEmpty(), "empty related tracks");
        Navidrome.Item playlist = api.playlists().get(0);
        require(playlist.kind == Navidrome.Kind.PLAYLIST && playlist.count == 3 && playlist.owner.equals("ana"),
                "playlist metadata");
        List<Navidrome.Item> editable = api.editablePlaylists();
        require(editable.size() == 1 && editable.get(0).id.equals("own"), "foreign and readonly playlists excluded");
        api.addToPlaylist("own+list", "s+3");
        api.createPlaylist("Selección & verano", "s+3");
        Navidrome.Result copied = api.createPlaylist("Cola & sábado", List.of("s+3", "a/b+ c", "s+3", "última"));
        require(copied.parent.id.equals("created") && copied.items.size() == 4
                && copied.items.get(0).id.equals(copied.items.get(2).id), "creation response supplies the saved playlist");
        require(api.createPlaylist("Solo confirmación", List.of("s+3")).parent == null,
                "servers that return no playlist still confirm creation");
        Navidrome.Result detail = api.playlist("p+1");
        require(detail.parent.id.equals(playlist.id) && detail.items.size() == 3
                && detail.items.get(0).id.equals("b") && detail.items.get(1).id.equals("a")
                && detail.items.get(2).id.equals("b"), "playlist order and repeated songs");
        require(api.search("pista bonita elé", null, 0, 12).size() == 3, "search artist, album and track");
        require(api.search("pista bonita elé", Navidrome.Kind.ARTIST, 30, 30).get(0).kind == Navidrome.Kind.ARTIST, "artist-only paging");
        require(api.search("pista bonita elé", Navidrome.Kind.ALBUM, 30, 30).get(0).kind == Navidrome.Kind.ALBUM, "album-only paging");
        require(api.search("pista bonita elé", Navidrome.Kind.SONG, 30, 30).get(0).kind == Navidrome.Kind.SONG, "song-only paging");
        List<Navidrome.Item> ranked = api.mostPlayed();
        require(OFFSETS.equals(List.of(0, 100, 200, 300, 360)), "ranking respects server page cap");
        require(ranked.size() == 50 && ranked.get(0).id.equals("359")
                && ranked.get(49).id.equals("310"), "rank matches full paginated catalog");
        OFFSETS.clear();
        ignoreOffset = true;
        api.mostPlayed();
        ignoreOffset = false;
        require(OFFSETS.equals(List.of(0, 100)), "ranking stops when the server ignores the offset");
        for (boolean enabled : new boolean[]{true, false}) {
            api.star(Navidrome.Kind.SONG, "song", enabled);
            api.star(Navidrome.Kind.ALBUM, "album+é", enabled);
            api.star(Navidrome.Kind.ARTIST, "artist /", enabled);
        }
        api.scrobble("song", 1234567);
        require(METHODS.containsAll(List.of("star", "unstar", "scrobble")), "writes use Navidrome endpoints");
        rejectPost = true;
        Navidrome getOnly = new Navidrome(api.server, api.user, SECRET);
        getOnly.ping();
        require(getOnly.artist("ar0").items.get(0).name.equals("Álbum") && rejectedPosts == 1,
                "a server that refuses POST is asked once, then by GET");
        rejectPost = false;

        expectXmlError("<subsonic-response status='failed'><error code='40'/></subsonic-response>", "contraseña");
        expectXmlError("<!DOCTYPE x [<!ENTITY file SYSTEM 'file:///etc/hostname'>]><subsonic-response status='ok'>&file;</subsonic-response>", "formato");
        expectXmlError("<html/>", "formato");
        StringBuilder crowded = new StringBuilder("<subsonic-response status='ok'><albumList2>");
        for (int i = 0; i <= Navidrome.MAX_RESPONSE_ITEMS; i++) crowded.append("<album id='").append(i).append("'/>");
        try {
            Navidrome.parse(bytes(crowded.append("</albumList2></subsonic-response>").toString()), "albumList2");
            throw new AssertionError("unbounded item list accepted");
        } catch (Navidrome.ApiException expected) {
            require(expected.getMessage().contains("demasiado grande"), expected.getMessage());
        }
        StringBuilder manyGenres = new StringBuilder("<subsonic-response status='ok'><genres>");
        for (int i = 0; i <= Navidrome.MAX_RESPONSE_ITEMS; i++) manyGenres.append("<genre songCount='1'>g").append(i).append("</genre>");
        try {
            Navidrome.parse(bytes(manyGenres.append("</genres></subsonic-response>").toString()), "genres");
            throw new AssertionError("unbounded genre list accepted");
        } catch (Navidrome.ApiException expected) {
            require(expected.getMessage().contains("demasiado grande"), expected.getMessage());
        }
        try {
            Navidrome.parse(endless(), "albumList2");
            throw new AssertionError("endless response accepted");
        } catch (Navidrome.ApiException expected) {
            require(expected.getMessage().contains("demasiado grande"), expected.getMessage());
        }
        System.out.println("OK — authentication, proxy URL, artist and album navigation, disc groups, search, favorites, playlists, full ranking, scrobble and invalid XML.");
    }

    private static String answer(URL url, String form) throws IOException {
        require(url.getPath().startsWith("/music/rest/"), "base URL prefix retained");
        String method = url.getPath().substring("/music/rest/".length()).replace(".view", "");
        METHODS.add(method);
        require(rejectPost ? form == null : form != null && url.getQuery() == null,
                "API calls carry the credentials in a POST body, never in the URL, unless the server refuses POST");
        Map<String, String> params = form == null ? query(url) : parameters(form);
        require(params.get("u").equals("Mix + User") && params.get("f").equals("xml"), "encoded user and response format");
        try {
            String expected = HexFormat.of().formatHex(MessageDigest.getInstance("MD5")
                    .digest((SECRET + params.get("s")).getBytes(StandardCharsets.UTF_8)));
            require(expected.equals(params.get("t")) && !params.containsKey("p"), "salted Subsonic token");
        } catch (java.security.NoSuchAlgorithmException e) {
            throw new AssertionError(e);
        }
        String body = switch (method) {
            case "ping" -> "";
            case "star", "unstar" -> {
                List<String> identifiers = List.of("id", "albumId", "artistId");
                require(identifiers.stream().filter(params::containsKey).count() == 1, "one favorite target");
                require("song".equals(params.get("id")) || "album+é".equals(params.get("albumId"))
                        || "artist /".equals(params.get("artistId")), "favorite target field and encoding");
                yield "";
            }
            case "scrobble" -> {
                require(params.get("time").equals("1234567") && params.get("submission").equals("true"), "scrobble params");
                yield "";
            }
            case "getArtists" -> "<artists><index name='B'><artist id='ar0' name='Björk &amp; friends'/>"
                    + "<artist id='ar1' name='Blur'/></index><index name='L'/>"
                    + "<index name='Ñ'><artist id='ar2' name='Ñu'/></index></artists>";
            case "getArtist" -> "<artist id='ar0' name='Björk'><album id='a0' name='Álbum'/></artist>";
            case "getAlbumList2" -> {
                require(params.get("size").equals("60") && params.get("offset").equals("60"), "album pagination params");
                yield "<albumList2><album id='a0' name='" + params.get("type") + "'/></albumList2>";
            }
            case "getAlbum" -> "<album id='a0' artistId='ar0'><song id='third' discNumber='2' track='1'/>"
                    + "<song id='second' track='2'/><song id='first' track='1' albumId='a0'/></album>";
            case "getSong" -> {
                require(params.get("id").equals("s+3") || params.get("id").equals("other"), "encoded song ID");
                yield "<song id='s+3' title='Tema' albumId='a0' artistId='ar0' starred='2026-01-01T00:00:00Z'/>";
            }
            case "getLyricsBySongId" -> switch (params.get("id")) {
                case "s+3" -> "<lyricsList><structuredLyrics synced='false'><line>Sin marcas</line></structuredLyrics>"
                        + "<structuredLyrics synced='true' offset='100'><line start='4000'>Sobre el mar</line>"
                        + "<line start='1000'>Brisa &amp; luz</line></structuredLyrics></lyricsList>";
                case "plain" -> "<lyricsList><structuredLyrics synced='false'><line>Primera línea</line>"
                        + "<line>Segunda línea</line></structuredLyrics></lyricsList>";
                case "none" -> "<lyricsList/>";
                case "large" -> "<lyricsList><structuredLyrics><line>" + "x".repeat(34_000)
                        + "</line></structuredLyrics></lyricsList>";
                default -> throw new AssertionError("Wrong song ID in lyrics request");
            };
            case "getGenres" -> "<genres><genre songCount='83' albumCount='12'>Rock &amp; canción</genre>"
                    + "<genre songCount='0'>Vacío</genre></genres>";
            case "getRandomSongs" -> {
                require(params.get("size").equals("40"), "bounded discovery request");
                String genre = params.get("genre");
                require(genre == null || genre.equals("Rock & canción"), "encoded genre");
                yield "<randomSongs><song id='demo' title='" + (genre == null ? "Todos" : "Rock &amp; canción")
                        + "'/></randomSongs>";
            }
            case "getSimilarSongs2" -> {
                require(params.get("count").equals("40"), "related track request is bounded");
                if (params.get("id").equals("none")) yield "<similarSongs2/>";
                require(params.get("id").equals("artista + número/1"), "related tracks use encoded artist ID");
                StringBuilder related = new StringBuilder("<similarSongs2><song id='related-0'/><album id='ignored'/>");
                for (int i = 0; i < 41; i++) related.append("<song id='related-").append(i).append("'/>");
                yield related.append("</similarSongs2>").toString();
            }
            case "getPlaylists" -> "<playlists><playlist id='p+1' name='Temas' owner='ana' songCount='3'/>"
                    + "<playlist id='smart' name='Automática' owner='Mix + User' readonly='true'/>"
                    + "<playlist id='own' name='Edición' owner='mix + user'/></playlists>";
            case "createPlaylist" -> {
                require(!params.containsKey("playlistId"), "create a new playlist");
                if ("Solo confirmación".equals(params.get("name"))) yield "";
                boolean bulk = "Cola & sábado".equals(params.get("name"));
                if (!bulk) {
                    require(params.get("name").equals("Selección & verano") && params.get("songId").equals("s+3"),
                            "create a playlist with the selected song");
                } else {
                    List<String> postedIds = new ArrayList<>();
                    for (String field : form.split("&")) {
                        if (field.startsWith("songId=")) {
                            postedIds.add(URLDecoder.decode(field.substring("songId=".length()), StandardCharsets.UTF_8));
                        }
                    }
                    require(postedIds.equals(List.of("s+3", "a/b+ c", "s+3", "última")),
                            "bulk creation preserves order and repeated track IDs");
                }
                yield !bulk ? "<playlist id='created'/>" : "<playlist id='created' name='Cola &amp; sábado'>"
                        + "<entry id='s+3'/><entry id='a/b+ c'/><entry id='s+3'/><entry id='última'/></playlist>";
            }
            case "updatePlaylist" -> {
                require(params.get("playlistId").equals("own+list") && params.get("songIdToAdd").equals("s+3")
                        && !params.containsKey("songIndexToRemove"), "append requested song only");
                yield "";
            }
            case "getPlaylist" -> {
                require(params.get("id").equals("p+1"), "encoded playlist id");
                yield "<playlist id='p+1' name='Temas' owner='ana' songCount='3'>"
                        + "<entry id='b' title='Segunda' track='2'/><entry id='a' title='Primera' track='1'/>"
                        + "<entry id='v' isVideo='true'/><entry id='folder' isDir='true'/>"
                        + "<entry id='b' title='Segunda' track='2'/></playlist>";
            }
            case "getStarred2" -> "<starred2><song id='song' starred='2026-01-01T00:00:00Z'/>"
                    + "<album id='song' name='Album' starred='2026-01-01T00:00:00Z'/>"
                    + "<artist id='song' name='Artista' starred='2026-01-01T00:00:00Z'/></starred2>";
            case "search3" -> search(params);
            default -> throw new AssertionError(method);
        };
        return HEADER + body + "</subsonic-response>";
    }

    private static String search(Map<String, String> params) {
        if (!params.get("query").isEmpty()) {
            require(params.get("query").equals("pista bonita elé"), "encoded search term");
            StringBuilder results = new StringBuilder("<searchResult3>");
            boolean all = params.get("artistCount").equals("12");
            for (String kind : List.of("artist", "album", "song")) {
                String count = params.get(kind + "Count");
                String offset = params.get(kind + "Offset");
                if (all) require(count.equals("12") && offset.equals("0"), "bounded preview");
                else require((count.equals("30") && offset.equals("30"))
                        || (count.equals("0") && offset.equals("0")), "offset applies to selected type");
                if (!count.equals("0")) results.append('<').append(kind).append(" id='match'/>");
            }
            return results.append("</searchResult3>").toString();
        }
        int requested = Integer.parseInt(params.get("songOffset"));
        OFFSETS.add(requested);
        int offset = ignoreOffset ? 0 : requested;
        require(params.get("artistCount").equals("0") && params.get("albumCount").equals("0"), "ranking requests tracks only");
        StringBuilder xml = new StringBuilder("<searchResult3>");
        for (int i = offset; i < Math.min(offset + 100, 360); i++) {
            if (i == 42) {
                xml.append("<song playCount='9'/>");
            } else if (i < 100) {
                xml.append("<song id='").append(i).append("'/>");
            } else {
                xml.append("<song id='").append(i).append("' playCount='").append(i).append("'/>");
            }
        }
        return xml.append("</searchResult3>").toString();
    }

    private static Map<String, String> query(URL url) {
        return parameters(url.getQuery());
    }

    private static Map<String, String> parameters(String body) {
        Map<String, String> parameters = new HashMap<>();
        for (String part : body.split("&")) {
            String[] pair = part.split("=", 2);
            parameters.put(pair[0], URLDecoder.decode(pair[1], StandardCharsets.UTF_8));
        }
        return parameters;
    }

    private static void expectXmlError(String text, String message) throws Exception {
        try {
            Navidrome.parse(bytes(text), "");
            throw new AssertionError("XML accepted: " + text);
        } catch (Navidrome.ApiException expected) {
            require(expected.getMessage().contains(message), expected.getMessage());
        }
    }

    private static java.io.InputStream endless() {
        byte[] head = "<subsonic-response status='ok'><albumList2>".getBytes(StandardCharsets.UTF_8);
        byte[] filler = "<!-- padding -->".getBytes(StandardCharsets.UTF_8);
        return new java.io.InputStream() {
            long position;

            @Override public int read() {
                long index = position++;
                return index < head.length ? head[(int) index] : filler[(int) ((index - head.length) % filler.length)];
            }
        };
    }

    private static ByteArrayInputStream bytes(String value) {
        return new ByteArrayInputStream(value.getBytes(StandardCharsets.UTF_8));
    }

    private static void require(boolean valid, String description) {
        if (!valid) throw new AssertionError(description);
    }
}
