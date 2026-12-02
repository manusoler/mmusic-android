package es.mmusic.android;

import android.app.PendingIntent;
import android.content.Intent;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;

import androidx.annotation.OptIn;
import androidx.media3.common.AudioAttributes;
import androidx.media3.common.C;
import androidx.media3.common.MediaItem;
import androidx.media3.common.Player;
import androidx.media3.common.util.UnstableApi;
import androidx.media3.exoplayer.DefaultLoadControl;
import androidx.media3.exoplayer.ExoPlayer;
import androidx.media3.exoplayer.source.ProgressiveMediaSource;
import androidx.media3.datasource.DefaultHttpDataSource;
import androidx.media3.datasource.ResolvingDataSource;
import androidx.media3.session.MediaSession;
import androidx.media3.session.MediaSessionService;

import com.google.common.util.concurrent.Futures;
import com.google.common.util.concurrent.ListenableFuture;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

@OptIn(markerClass = UnstableApi.class)
public final class PlaybackService extends MediaSessionService implements Player.Listener {
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final ExecutorService reports = Executors.newSingleThreadExecutor();
    private final Runnable reportThreshold = this::checkReport;
    private ExoPlayer player;
    private MediaSession session;
    private String songId, songAccount;
    private long songDuration;
    private ConnectionStore store;
    private long startedAt, accumulated, playingSince = -1;
    private boolean reported;

    @Override public void onCreate() {
        super.onCreate();
        store = new ConnectionStore(this);
        DefaultHttpDataSource.Factory http = new DefaultHttpDataSource.Factory()
                .setUserAgent("MMusic/1.0")
                .setConnectTimeoutMs(8_000)
                .setReadTimeoutMs(12_000);
        ResolvingDataSource.Factory sources = new ResolvingDataSource.Factory(http, spec -> {
            Navidrome api = accountFor(spec.uri.getAuthority());
            String id = spec.uri.getLastPathSegment();
            if (api == null || id == null) throw new IOException("Conexión no disponible.");
            return spec.withUri(Uri.parse(api.stream(id)));
        });
        DefaultLoadControl buffers = new DefaultLoadControl.Builder()
                .setBufferDurationsMs(15_000, 30_000, 1_000, 2_500)
                .setTargetBufferBytes(4 * 1024 * 1024)
                .build();
        AudioAttributes audio = new AudioAttributes.Builder().setUsage(C.USAGE_MEDIA)
                .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC).build();
        player = new ExoPlayer.Builder(this)
                .setMediaSourceFactory(new ProgressiveMediaSource.Factory(sources))
                .setLoadControl(buffers)
                .setAudioAttributes(audio, true)
                .setHandleAudioBecomingNoisy(true)
                .setWakeMode(C.WAKE_MODE_LOCAL)
                .build();
        player.addListener(this);

        Intent intent = new Intent(this, MainActivity.class).setFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP);
        PendingIntent open = PendingIntent.getActivity(this, 0, intent, PendingIntent.FLAG_IMMUTABLE);
        session = new MediaSession.Builder(this, player)
                .setSessionActivity(open)
                .setCallback(new MediaSession.Callback() {
                    @Override public ListenableFuture<List<MediaItem>> onAddMediaItems(
                            MediaSession session, MediaSession.ControllerInfo controller, List<MediaItem> items) {
                        if (!getPackageName().equals(controller.getPackageName())) {
                            return Futures.immediateFailedFuture(new SecurityException());
                        }
                        ArrayList<MediaItem> resolved = new ArrayList<>(items.size());
                        for (MediaItem item : items) {
                            Uri uri = item.requestMetadata.mediaUri;
                            if (uri == null || !"mmusic".equals(uri.getScheme())
                                    || !item.mediaId.equals(uri.getLastPathSegment())) {
                                return Futures.immediateFailedFuture(new IllegalArgumentException());
                            }
                            resolved.add(item.buildUpon().setUri(uri).build());
                        }
                        return Futures.immediateFuture(resolved);
                    }
                }).build();
    }

    @Override public MediaSession onGetSession(MediaSession.ControllerInfo controllerInfo) {
        return session;
    }

    @Override public void onMediaItemTransition(MediaItem item, int reason) {
        saveElapsed();
        submitIfEligible();
        songId = item == null ? null : item.mediaId;
        Uri uri = item == null ? null : item.requestMetadata.mediaUri;
        songAccount = uri == null ? null : uri.getAuthority();
        songDuration = player.getDuration();
        startedAt = System.currentTimeMillis();
        accumulated = 0;
        playingSince = player.isPlaying() ? SystemClock.elapsedRealtime() : -1;
        reported = false;
        scheduleReport();
    }

    @Override public void onIsPlayingChanged(boolean playing) {
        saveElapsed();
        playingSince = playing ? SystemClock.elapsedRealtime() : -1;
        checkReport();
    }

    @Override public void onPlaybackStateChanged(int state) {
        if (state == Player.STATE_ENDED) {
            saveElapsed();
            submitIfEligible();
        } else if (state == Player.STATE_READY) {
            songDuration = player.getDuration();
            checkReport();
        }
    }

    @Override public void onEvents(Player current, Player.Events events) {
        if (songId != null && events.contains(Player.EVENT_TIMELINE_CHANGED)) {
            long duration = current.getDuration();
            if (duration > 0) {
                songDuration = duration;
                checkReport();
            }
        }
    }

    private void saveElapsed() {
        if (playingSince >= 0) {
            long now = SystemClock.elapsedRealtime();
            accumulated += now - playingSince;
            playingSince = now;
        }
    }

    private void checkReport() {
        saveElapsed();
        submitIfEligible();
        scheduleReport();
    }

    private long threshold() {
        return songDuration > 0 ? Math.min(120_000, Math.max(500, songDuration / 2)) : 120_000;
    }

    private void scheduleReport() {
        handler.removeCallbacks(reportThreshold);
        if (songId != null && !reported && playingSince >= 0) {
            long elapsed = accumulated + (SystemClock.elapsedRealtime() - playingSince);
            handler.postDelayed(reportThreshold, Math.max(1, threshold() - elapsed));
        }
    }

    private void submitIfEligible() {
        if (songId == null || reported || accumulated < threshold()) return;
        reported = true;
        String id = songId;
        String identity = songAccount;
        long time = startedAt;
        reports.execute(() -> {
            try {
                Navidrome api = accountFor(identity);
                if (api != null) api.scrobble(id, time);
            } catch (IOException ignored) {
                // Playback stays independent of history reporting.
            }
        });
    }

    private Navidrome accountFor(String identity) throws IOException {
        try {
            Navidrome api = store.load();
            return api != null && api.identity.equals(identity) ? api : null;
        } catch (Exception e) {
            throw new IOException("No se pudo recuperar la conexión.", e);
        }
    }

    @Override public void onDestroy() {
        handler.removeCallbacks(reportThreshold);
        player.removeListener(this);
        session.release();
        player.release();
        reports.shutdown();
        super.onDestroy();
    }
}
