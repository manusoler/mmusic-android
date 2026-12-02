package es.mmusic.android;

import android.net.Uri;

import androidx.media3.common.MediaItem;
import androidx.media3.common.MediaMetadata;

final class MusicTrack {
    private MusicTrack() {}

    static MediaItem item(String account, String id, String title, String artist, String album) {
        Uri track = new Uri.Builder().scheme("mmusic").authority(account).appendPath(id).build();
        MediaMetadata metadata = new MediaMetadata.Builder()
                .setTitle(title).setArtist(artist).setAlbumTitle(album).build();
        MediaItem.RequestMetadata request = new MediaItem.RequestMetadata.Builder().setMediaUri(track).build();
        return new MediaItem.Builder().setMediaId(id).setMediaMetadata(metadata)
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
        return new QueueStore.Track(item.mediaId, text(metadata.title), text(metadata.artist), text(metadata.albumTitle));
    }

    private static String text(CharSequence text) {
        return text == null ? "" : text.toString();
    }
}
