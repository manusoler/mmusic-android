package es.mmusic.android;

import android.os.Bundle;

import androidx.media3.session.SessionCommand;

final class QueueCommand {
    static final SessionCommand INSERT = new SessionCommand("es.mmusic.android.INSERT_TRACK", Bundle.EMPTY);
    static final SessionCommand MOVE_NEXT = new SessionCommand("es.mmusic.android.MOVE_TRACK_NEXT", Bundle.EMPTY);

    private QueueCommand() {}

    static Bundle insert(Navidrome account, Navidrome.Item track, boolean next) {
        Bundle args = new Bundle();
        args.putString("account", account.identity);
        args.putString("id", track.id);
        args.putString("title", track.name);
        args.putString("artist", track.artist);
        args.putString("album", track.album);
        args.putString("cover", track.cover);
        args.putString("albumId", track.albumId);
        args.putString("artistId", track.artistId);
        args.putBoolean("next", next);
        return args;
    }

    static Bundle moveNext(int index, String trackUri) {
        Bundle args = new Bundle();
        args.putInt("index", index);
        args.putString("track", trackUri);
        return args;
    }
}
