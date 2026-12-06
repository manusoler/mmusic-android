package es.mmusic.android;

import android.os.Bundle;

import androidx.media3.session.SessionCommand;

final class QueueCommand {
    static final SessionCommand INSERT = new SessionCommand("es.mmusic.android.INSERT_TRACK", Bundle.EMPTY);
    static final SessionCommand MOVE = new SessionCommand("es.mmusic.android.MOVE_TRACK", Bundle.EMPTY);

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
        args.putInt("seconds", track.seconds);
        args.putBoolean("next", next);
        return args;
    }

    /** {@code where} is one of {@link QueueOrder#NEXT}, {@link QueueOrder#UP}, {@link QueueOrder#DOWN} or {@link QueueOrder#LAST}. */
    static Bundle move(int index, String trackUri, int where) {
        Bundle args = new Bundle();
        args.putInt("index", index);
        args.putInt("where", where);
        args.putString("track", trackUri);
        return args;
    }
}
