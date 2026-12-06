package es.mmusic.android;

import android.net.Uri;

import androidx.media3.common.MediaItem;
import androidx.media3.common.MediaMetadata;
import androidx.media3.common.Player;
import androidx.media3.common.Timeline;

final class MusicTrack {
    private static final String COVER_PARAMETER = "cover";
    private static final String ALBUM_PARAMETER = "album";
    private static final String ARTIST_PARAMETER = "artist";
    static final String ARTWORK_SCHEME = "mmusic-artwork";

    private MusicTrack() {}

    static MediaItem item(String account, String id, String title, String artist, String album, String cover,
                          String albumId, String artistId, int seconds) {
        return buildItem(account, id, title, artist, album, cover, albumId, artistId, seconds, false);
    }

    static MediaItem playableItem(String account, String id, String title, String artist, String album, String cover,
                                  String albumId, String artistId, int seconds) {
        return buildItem(account, id, title, artist, album, cover, albumId, artistId, seconds, true);
    }

    private static MediaItem buildItem(String account, String id, String title, String artist, String album,
                                       String cover, String albumId, String artistId, int seconds, boolean playable) {
        Uri.Builder track = new Uri.Builder().scheme("mmusic").authority(account).appendPath(id);
        if (!cover.isEmpty()) track.appendQueryParameter(COVER_PARAMETER, cover);
        if (!albumId.isEmpty()) track.appendQueryParameter(ALBUM_PARAMETER, albumId);
        if (!artistId.isEmpty()) track.appendQueryParameter(ARTIST_PARAMETER, artistId);
        MediaMetadata.Builder metadata = new MediaMetadata.Builder()
                .setTitle(title).setArtist(artist).setAlbumTitle(album);
        // Known before the song is loaded: the player shows it and can seek in a queue reopened from disk.
        if (seconds > 0) metadata.setDurationMs(seconds * 1_000L);
        if (!cover.isEmpty()) {
            metadata.setArtworkUri(new Uri.Builder().scheme(ARTWORK_SCHEME).authority(account).appendPath(cover).build());
        }
        Uri uri = track.build();
        MediaItem.RequestMetadata request = new MediaItem.RequestMetadata.Builder().setMediaUri(uri).build();
        MediaItem.Builder item = new MediaItem.Builder().setMediaId(id).setMediaMetadata(metadata.build())
                .setRequestMetadata(request);
        if (playable) item.setUri(uri);
        return item.build();
    }

    static MediaItem resolve(MediaItem item) {
        Uri uri = item.requestMetadata.mediaUri;
        if (uri == null || !"mmusic".equals(uri.getScheme()) || !item.mediaId.equals(uri.getLastPathSegment())) {
            throw new IllegalArgumentException("Invalid media item");
        }
        return item.buildUpon().setUri(uri).build();
    }

    static QueueStore.Track describe(MediaItem item) {
        MediaMetadata metadata = item.mediaMetadata;
        Uri track = item.requestMetadata.mediaUri;
        return new QueueStore.Track(item.mediaId, text(metadata.title), text(metadata.artist),
                text(metadata.albumTitle), artworkId(track), parameter(track, ALBUM_PARAMETER),
                parameter(track, ARTIST_PARAMETER), seconds(metadata));
    }

    /** The length saved with the item, in whole seconds; 0 when unknown. */
    static int seconds(MediaMetadata metadata) {
        Long duration = metadata.durationMs;
        return duration == null || duration <= 0 ? 0 : (int) Math.min(Integer.MAX_VALUE, duration / 1_000);
    }

    static String artworkId(Uri track) {
        return parameter(track, COVER_PARAMETER);
    }

    private static String parameter(Uri track, String name) {
        if (track == null || !track.isHierarchical()) return "";
        return text(track.getQueryParameter(name));
    }

    static int[] shuffledIndices(Timeline timeline) {
        int[] order = new int[timeline.getWindowCount()];
        int index = timeline.getFirstWindowIndex(true);
        for (int i = 0; i < order.length; i++) {
            order[i] = index;
            index = timeline.getNextWindowIndex(index, Player.REPEAT_MODE_OFF, true);
        }
        return order;
    }

    private static String text(CharSequence text) {
        return text == null ? "" : text.toString();
    }
}
