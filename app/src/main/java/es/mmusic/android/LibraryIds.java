package es.mmusic.android;

import java.io.UnsupportedEncodingException;
import java.net.URLDecoder;
import java.net.URLEncoder;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Media ids of the library that Android Auto and other car screens browse: a kind and its parts, joined by
 * «/», each part encoded so that a Navidrome id or a search with a «/» in it cannot shift the others.
 */
final class LibraryIds {
    static final String ROOT = "root";
    static final String FAVORITES = "favorites";
    static final String ALBUMS = "albums";
    static final String ARTISTS = "artists";
    static final String PLAYLISTS = "playlists";
    /** A list of albums in one {@link Navidrome.AlbumOrder}. */
    static final String ORDER = "order";
    static final String ALBUM = "album";
    static final String ARTIST = "artist";
    static final String PLAYLIST = "playlist";
    /** A song and where it was chosen, so the queue holds the rest of that list: song/container/containerId/songId. */
    static final String SONG = "song";
    /** Containers of a song besides an album and a playlist. */
    static final String SEARCH = "search";

    private LibraryIds() {}

    static String of(String kind, String... parts) {
        StringBuilder id = new StringBuilder(kind);
        try {
            // The Charset overloads need Android 13; the name of UTF-8 is always supported.
            for (String part : parts) id.append('/').append(URLEncoder.encode(part, "UTF-8"));
        } catch (UnsupportedEncodingException impossible) {
            throw new AssertionError(impossible);
        }
        return id.toString();
    }

    static String song(String container, String containerId, String songId) {
        return of(SONG, container, containerId, songId);
    }

    /** The kind followed by its decoded parts, or null when the id is not one of this library's. */
    static List<String> parse(String id) {
        if (id == null || id.isEmpty()) return null;
        String[] pieces = id.split("/", -1);
        int expected = switch (pieces[0]) {
            case ROOT, FAVORITES, ALBUMS, ARTISTS, PLAYLISTS -> 1;
            case ORDER, ALBUM, ARTIST, PLAYLIST -> 2;
            case SONG -> 4;
            default -> -1;
        };
        if (pieces.length != expected) return null;
        ArrayList<String> parts = new ArrayList<>(pieces.length);
        parts.add(pieces[0]);
        try {
            for (int i = 1; i < pieces.length; i++) {
                String part = URLDecoder.decode(pieces[i], "UTF-8");
                // Every part names something, except the container id of the favourites.
                if (part.isEmpty() && !(i == 2 && SONG.equals(pieces[0]) && FAVORITES.equals(pieces[1]))) return null;
                parts.add(part);
            }
        } catch (IllegalArgumentException | UnsupportedEncodingException malformed) {
            return null;
        }
        return Collections.unmodifiableList(parts);
    }

    /** One page of a list, as a browser asks for it; empty past the end or for a page that makes no sense. */
    static <T> List<T> page(List<T> all, int page, int pageSize) {
        if (page < 0 || pageSize < 1) return List.of();
        long from = (long) page * pageSize;
        if (from >= all.size()) return List.of();
        return all.subList((int) from, (int) Math.min(all.size(), from + pageSize));
    }
}
