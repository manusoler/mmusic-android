package es.mmusic.android;

import android.net.Uri;

import androidx.media3.common.MediaItem;
import androidx.media3.common.MediaMetadata;
import androidx.media3.common.Player;
import androidx.media3.common.Timeline;

final class MusicTrack {
    private static final String COVER_PARAMETER = "cover";
    static final String ARTWORK_SCHEME = "mmusic-artwork";

    private MusicTrack() {}

    static MediaItem item(String account, String id, String title, String artist, String album, String cover) {
        Uri.Builder track = new Uri.Builder().scheme("mmusic").authority(account).appendPath(id);
        if (!cover.isEmpty()) track.appendQueryParameter(COVER_PARAMETER, cover);
        MediaMetadata.Builder metadata = new MediaMetadata.Builder()
                .setTitle(title).setArtist(artist).setAlbumTitle(album);
        if (!cover.isEmpty()) {
            metadata.setArtworkUri(new Uri.Builder().scheme(ARTWORK_SCHEME).authority(account).appendPath(cover).build());
        }
        MediaItem.RequestMetadata request = new MediaItem.RequestMetadata.Builder().setMediaUri(track.build()).build();
        return new MediaItem.Builder().setMediaId(id).setMediaMetadata(metadata.build())
                .setRequestMetadata(request).build();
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
        return new QueueStore.Track(item.mediaId, text(metadata.title), text(metadata.artist),
                text(metadata.albumTitle), artworkId(item.requestMetadata.mediaUri));
    }

    static String artworkId(Uri track) {
        if (track == null || !track.isHierarchical()) return "";
        return text(track.getQueryParameter(COVER_PARAMETER));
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
