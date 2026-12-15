package es.mmusic.android;

import android.net.Uri;
import android.os.Bundle;

import androidx.annotation.OptIn;
import androidx.media3.common.MediaItem;
import androidx.media3.common.MediaMetadata;
import androidx.media3.common.util.UnstableApi;
import androidx.media3.session.MediaConstants;
import androidx.media3.session.MediaSession;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

/**
 * The library as Android Auto shows it: four tabs (Favoritas, Álbumes, Artistas, Listas) and the albums,
 * artists, lists and songs below them, read from Navidrome when the car asks. Every method may block on the
 * network, so call them off the main thread.
 */
@OptIn(markerClass = UnstableApi.class)
final class MediaLibraryTree {
    /** Navidrome orders offered under Álbumes, each a list of its first page of albums. */
    private static final Navidrome.AlbumOrder[] ORDERS = {
            Navidrome.AlbumOrder.RECENT, Navidrome.AlbumOrder.NEWEST, Navidrome.AlbumOrder.FREQUENT};
    private static final int SEARCH_SIZE = 20;
    private static final int VOICE_SIZE = Navidrome.DISCOVERY_SIZE;

    /** No server is saved on this phone yet, or it was forgotten. */
    static final class NotConnected extends IOException {
        private static final long serialVersionUID = 1L;
    }

    private final ConnectionStore store;
    private final String packageName;

    MediaLibraryTree(ConnectionStore store, String packageName) {
        this.store = store;
        this.packageName = packageName;
    }

    MediaItem root() {
        return folder(LibraryIds.ROOT, "MMusic", null, MediaMetadata.MEDIA_TYPE_FOLDER_MIXED, null);
    }

    /** The tabs and the folder of each order: everything that does not need the server to be described. */
    MediaItem staticItem(String id) {
        if (LibraryIds.ROOT.equals(id)) return root();
        for (MediaItem tab : tabs()) if (tab.mediaId.equals(id)) return tab;
        for (MediaItem order : orders()) if (order.mediaId.equals(id)) return order;
        return null;
    }

    List<MediaItem> children(String parentId) throws IOException {
        List<String> node = LibraryIds.parse(parentId);
        if (node == null) throw new IllegalArgumentException("Unknown media id");
        String kind = node.get(0);
        if (LibraryIds.ROOT.equals(kind)) return tabs();
        if (LibraryIds.ALBUMS.equals(kind)) return orders();
        Navidrome api = account();
        return switch (kind) {
            case LibraryIds.FAVORITES -> grouped(api.favorites(), LibraryIds.FAVORITES, "");
            case LibraryIds.ARTISTS -> artists(api.artists().items);
            case LibraryIds.PLAYLISTS -> playlists(api.playlists());
            case LibraryIds.ORDER -> albums(api.albums(order(node.get(1)), 0));
            case LibraryIds.ALBUM -> songs(api, api.album(node.get(1)).items, LibraryIds.ALBUM, node.get(1));
            case LibraryIds.ARTIST -> albums(api.artist(node.get(1)).items);
            case LibraryIds.PLAYLIST -> songs(api, api.playlist(node.get(1)).items, LibraryIds.PLAYLIST, node.get(1));
            default -> throw new IllegalArgumentException("Not a folder");
        };
    }

    /** Songs, albums and artists that match, grouped under headers like the app's search. */
    List<MediaItem> search(String query) throws IOException {
        String text = query == null ? "" : query.trim();
        if (text.isEmpty()) return List.of();
        return grouped(account().search(text, null, 0, SEARCH_SIZE), LibraryIds.SEARCH, text);
    }

    /**
     * The queue for an item chosen in the car: a whole album or list, or a song followed by the rest of the
     * list it was chosen from. Null when the id is not playable.
     */
    MediaSession.MediaItemsWithStartPosition play(String mediaId) throws IOException {
        List<String> node = LibraryIds.parse(mediaId);
        if (node == null) return null;
        Navidrome api = account();
        return switch (node.get(0)) {
            case LibraryIds.ALBUM -> queue(api, api.album(node.get(1)).items, null);
            case LibraryIds.PLAYLIST -> queue(api, api.playlist(node.get(1)).items, null);
            case LibraryIds.SONG -> {
                String container = node.get(1), containerId = node.get(2), songId = node.get(3);
                List<Navidrome.Item> list = switch (container) {
                    case LibraryIds.ALBUM -> api.album(containerId).items;
                    case LibraryIds.PLAYLIST -> api.playlist(containerId).items;
                    case LibraryIds.FAVORITES -> api.favorites();
                    case LibraryIds.SEARCH -> api.search(containerId, Navidrome.Kind.SONG, 0, VOICE_SIZE);
                    default -> List.of();
                };
                MediaSession.MediaItemsWithStartPosition queue = queue(api, list, songId);
                // The list changed since the car showed it: play the chosen song on its own.
                yield queue != null ? queue : queue(api, List.of(api.song(songId)), songId);
            }
            default -> null;
        };
    }

    /** Items to add at the end of the queue: a song alone, or every song of an album or list. */
    List<MediaItem> add(String mediaId) throws IOException {
        List<String> node = LibraryIds.parse(mediaId);
        if (node != null && LibraryIds.SONG.equals(node.get(0))) {
            Navidrome api = account();
            return playable(api, List.of(api.song(node.get(3))));
        }
        MediaSession.MediaItemsWithStartPosition queue = play(mediaId);
        return queue == null ? List.of() : queue.mediaItems;
    }

    /** «Ok Google, pon … en MMusic»: the songs that match, or else the first album that does. */
    MediaSession.MediaItemsWithStartPosition playSearch(String query) throws IOException {
        String text = query == null ? "" : query.trim();
        Navidrome api = account();
        if (text.isEmpty()) return queue(api, api.randomSongs(""), null);
        MediaSession.MediaItemsWithStartPosition songs =
                queue(api, api.search(text, Navidrome.Kind.SONG, 0, VOICE_SIZE), null);
        if (songs != null) return songs;
        for (Navidrome.Item album : api.search(text, Navidrome.Kind.ALBUM, 0, 1)) {
            if (album.kind == Navidrome.Kind.ALBUM) return queue(api, api.album(album.id).items, null);
        }
        return null;
    }

    private Navidrome account() throws IOException {
        Navidrome api;
        try {
            api = store.load();
        } catch (Exception e) {
            throw new IOException("No se pudo recuperar la conexión.", e);
        }
        if (api == null) throw new NotConnected();
        return api;
    }

    private static Navidrome.AlbumOrder order(String name) {
        for (Navidrome.AlbumOrder order : ORDERS) if (order.name().equals(name)) return order;
        throw new IllegalArgumentException("Unknown album order");
    }

    private List<MediaItem> tabs() {
        return List.of(
                folder(LibraryIds.FAVORITES, "Favoritas", icon(R.drawable.ic_favorites),
                        MediaMetadata.MEDIA_TYPE_FOLDER_MIXED, null),
                folder(LibraryIds.ALBUMS, "Álbumes", icon(R.drawable.ic_albums),
                        MediaMetadata.MEDIA_TYPE_FOLDER_ALBUMS, null),
                folder(LibraryIds.ARTISTS, "Artistas", icon(R.drawable.ic_artists),
                        MediaMetadata.MEDIA_TYPE_FOLDER_ARTISTS, null),
                folder(LibraryIds.PLAYLISTS, "Listas", icon(R.drawable.ic_playlists),
                        MediaMetadata.MEDIA_TYPE_FOLDER_PLAYLISTS, null));
    }

    private List<MediaItem> orders() {
        ArrayList<MediaItem> folders = new ArrayList<>(ORDERS.length);
        for (Navidrome.AlbumOrder order : ORDERS) {
            folders.add(folder(LibraryIds.of(LibraryIds.ORDER, order.name()), order.label, null,
                    MediaMetadata.MEDIA_TYPE_FOLDER_ALBUMS, gridChildren()));
        }
        return folders;
    }

    private Uri icon(int drawable) {
        return new Uri.Builder().scheme("android.resource").authority(packageName)
                .appendPath(Integer.toString(drawable)).build();
    }

    /** Songs first, then albums and artists, each under its header, as favourites and search results. */
    private List<MediaItem> grouped(List<Navidrome.Item> found, String container, String containerId)
            throws IOException {
        Navidrome api = account();
        ArrayList<MediaItem> songs = new ArrayList<>(), albums = new ArrayList<>(), artists = new ArrayList<>();
        for (Navidrome.Item item : found) {
            switch (item.kind) {
                case SONG -> songs.add(song(api, item, LibraryIds.song(container, containerId, item.id), "Canciones"));
                case ALBUM -> albums.add(album(api.identity, item, "Álbumes"));
                case ARTIST -> artists.add(artist(api.identity, item, "Artistas"));
                default -> { }
            }
        }
        songs.addAll(albums);
        songs.addAll(artists);
        return songs;
    }

    private List<MediaItem> albums(List<Navidrome.Item> found) throws IOException {
        String account = account().identity;
        ArrayList<MediaItem> items = new ArrayList<>(found.size());
        for (Navidrome.Item item : found) if (item.kind == Navidrome.Kind.ALBUM) items.add(album(account, item, null));
        return items;
    }

    private List<MediaItem> artists(List<Navidrome.Item> found) throws IOException {
        String account = account().identity;
        ArrayList<MediaItem> items = new ArrayList<>(found.size());
        for (Navidrome.Item item : found) {
            if (item.kind == Navidrome.Kind.ARTIST) items.add(artist(account, item, null));
        }
        return items;
    }

    private List<MediaItem> playlists(List<Navidrome.Item> found) throws IOException {
        String account = account().identity;
        ArrayList<MediaItem> items = new ArrayList<>(found.size());
        for (Navidrome.Item item : found) {
            if (item.kind != Navidrome.Kind.PLAYLIST) continue;
            items.add(entry(LibraryIds.of(LibraryIds.PLAYLIST, item.id), item.name, count(item.count, "canción", "canciones"),
                    artwork(account, item.cover), MediaMetadata.MEDIA_TYPE_PLAYLIST, true, true, null));
        }
        return items;
    }

    private List<MediaItem> songs(Navidrome api, List<Navidrome.Item> found, String container, String containerId) {
        ArrayList<MediaItem> items = new ArrayList<>(found.size());
        for (Navidrome.Item item : found) {
            if (item.kind == Navidrome.Kind.SONG) {
                items.add(song(api, item, LibraryIds.song(container, containerId, item.id), null));
            }
        }
        return items;
    }

    private MediaItem album(String account, Navidrome.Item item, String group) {
        Bundle extras = gridChildren();
        if (group != null) extras.putString(MediaConstants.EXTRAS_KEY_CONTENT_STYLE_GROUP_TITLE, group);
        return entry(LibraryIds.of(LibraryIds.ALBUM, item.id), item.name, item.artist, artwork(account, item.cover),
                MediaMetadata.MEDIA_TYPE_ALBUM, true, true, extras);
    }

    private MediaItem artist(String account, Navidrome.Item item, String group) {
        // Its albums show as covers, like the artist's page in the app.
        Bundle extras = gridChildren();
        if (group != null) extras.putString(MediaConstants.EXTRAS_KEY_CONTENT_STYLE_GROUP_TITLE, group);
        return entry(LibraryIds.of(LibraryIds.ARTIST, item.id), item.name, count(item.count, "álbum", "álbumes"),
                artwork(account, item.cover), MediaMetadata.MEDIA_TYPE_ARTIST, true, false, extras);
    }

    private static MediaItem song(Navidrome api, Navidrome.Item item, String id, String group) {
        MediaMetadata.Builder metadata = new MediaMetadata.Builder()
                .setTitle(item.name).setArtist(item.artist).setAlbumTitle(item.album).setSubtitle(item.artist)
                .setArtworkUri(artwork(api.identity, item.cover))
                .setIsBrowsable(false).setIsPlayable(true).setMediaType(MediaMetadata.MEDIA_TYPE_MUSIC);
        if (item.seconds > 0) metadata.setDurationMs(item.seconds * 1_000L);
        if (group != null) {
            Bundle extras = new Bundle();
            extras.putString(MediaConstants.EXTRAS_KEY_CONTENT_STYLE_GROUP_TITLE, group);
            metadata.setExtras(extras);
        }
        return new MediaItem.Builder().setMediaId(id).setMediaMetadata(metadata.build()).build();
    }

    private static MediaItem folder(String id, String title, Uri icon, int type, Bundle extras) {
        return entry(id, title, null, icon, type, true, false, extras);
    }

    private static MediaItem entry(String id, String title, String subtitle, Uri artwork, int type,
                                   boolean browsable, boolean playable, Bundle extras) {
        MediaMetadata.Builder metadata = new MediaMetadata.Builder().setTitle(title).setSubtitle(subtitle)
                .setArtworkUri(artwork).setIsBrowsable(browsable).setIsPlayable(playable).setMediaType(type);
        if (type == MediaMetadata.MEDIA_TYPE_ALBUM) metadata.setArtist(subtitle);
        if (extras != null) metadata.setExtras(extras);
        return new MediaItem.Builder().setMediaId(id).setMediaMetadata(metadata.build()).build();
    }

    private static Bundle gridChildren() {
        Bundle extras = new Bundle();
        extras.putInt(MediaConstants.EXTRAS_KEY_CONTENT_STYLE_BROWSABLE,
                MediaConstants.EXTRAS_VALUE_CONTENT_STYLE_GRID_ITEM);
        extras.putInt(MediaConstants.EXTRAS_KEY_CONTENT_STYLE_PLAYABLE,
                MediaConstants.EXTRAS_VALUE_CONTENT_STYLE_GRID_ITEM);
        return extras;
    }

    private static Uri artwork(String account, String cover) {
        return cover == null || cover.isEmpty() ? null : MusicTrack.artworkUri(account, cover);
    }

    private static String count(int count, String one, String many) {
        return count <= 0 ? null : count + " " + (count == 1 ? one : many);
    }

    private static MediaSession.MediaItemsWithStartPosition queue(Navidrome api, List<Navidrome.Item> found,
                                                                  String startId) {
        List<MediaItem> items = playable(api, found);
        if (items.isEmpty()) return null;
        int start = 0;
        if (startId != null) {
            start = -1;
            for (int i = 0; i < items.size() && start < 0; i++) if (items.get(i).mediaId.equals(startId)) start = i;
            if (start < 0) return null;
        }
        return new MediaSession.MediaItemsWithStartPosition(items, start, 0);
    }

    /** The songs of a list as the app's own queue items, so the rest of the service treats them the same. */
    private static List<MediaItem> playable(Navidrome api, List<Navidrome.Item> found) {
        ArrayList<MediaItem> items = new ArrayList<>(found.size());
        for (Navidrome.Item track : found) {
            if (track.kind != Navidrome.Kind.SONG || items.size() >= QueueStore.MAX_TRACKS) continue;
            items.add(MusicTrack.playableItem(api.identity, track.id, track.name, track.artist, track.album,
                    track.cover, track.albumId, track.artistId, track.seconds));
        }
        return items;
    }
}
