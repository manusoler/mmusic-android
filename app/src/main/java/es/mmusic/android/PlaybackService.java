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
import androidx.media3.common.Timeline;
import androidx.media3.common.util.UnstableApi;
import androidx.media3.exoplayer.DefaultLoadControl;
import androidx.media3.exoplayer.ExoPlayer;
import androidx.media3.exoplayer.source.ProgressiveMediaSource;
import androidx.media3.exoplayer.source.ShuffleOrder;
import androidx.media3.datasource.DataSource;
import androidx.media3.datasource.DataSpec;
import androidx.media3.datasource.DefaultHttpDataSource;
import androidx.media3.datasource.ResolvingDataSource;
import androidx.media3.session.MediaSession;
import androidx.media3.session.MediaSessionService;

import com.google.common.util.concurrent.Futures;
import com.google.common.util.concurrent.ListenableFuture;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;

@OptIn(markerClass = UnstableApi.class)
public final class PlaybackService extends MediaSessionService implements Player.Listener {
    private static final long CHECKPOINT_MS = 60_000;
    private static final ExecutorService SNAPSHOTS = new ThreadPoolExecutor(
            0, 1, 30, TimeUnit.SECONDS, new LinkedBlockingQueue<>());

    private final Handler handler = new Handler(Looper.getMainLooper());
    private final ExecutorService reports = Executors.newSingleThreadExecutor();
    private final Runnable reportThreshold = this::checkReport;
    private final Runnable checkpoint = this::checkpoint;
    private QueueStore queueStore;
    private String queueRevision;
    private boolean restoring, restoreAllowed = true, destroyed;
    private QueueStore.Cursor lastCursor;
    private ExoPlayer player;
    private MediaSession session;
    private String songId, songAccount;
    private long songDuration;
    private ConnectionStore store;
    private DataUsage dataUsage;
    private long startedAt, accumulated, playingSince = -1;
    private boolean reported;

    @Override public void onCreate() {
        super.onCreate();
        store = new ConnectionStore(this);
        dataUsage = new DataUsage(this);
        queueStore = new QueueStore(getNoBackupFilesDir().toPath());
        DefaultHttpDataSource.Factory http = new DefaultHttpDataSource.Factory()
                .setUserAgent("MMusic/1.0")
                .setConnectTimeoutMs(8_000)
                .setReadTimeoutMs(12_000);
        DataSource.Factory sources = () -> new ResolvingDataSource(http.createDataSource(), new StreamResolver());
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
                        try {
                            for (MediaItem item : items) resolved.add(MusicTrack.resolve(item));
                        } catch (IllegalArgumentException error) {
                            return Futures.immediateFailedFuture(error);
                        }
                        restoreAllowed = false;
                        return Futures.immediateFuture(resolved);
                    }
                }).build();
        restoreQueue();
    }

    private final class StreamResolver implements ResolvingDataSource.Resolver {
        private Uri track;
        private int maxBitRate;

        @Override public DataSpec resolveDataSpec(DataSpec spec) throws IOException {
            Navidrome api = accountFor(spec.uri.getAuthority());
            String id = spec.uri.getLastPathSegment();
            if (api == null || id == null) throw new IOException("Conexión no disponible.");
            // Keep the same representation when the extractor reopens an HTTP byte range.
            if (!spec.uri.equals(track)) {
                maxBitRate = dataUsage.streamBitRate();
                track = spec.uri;
            }
            return spec.withUri(Uri.parse(api.stream(id, maxBitRate)));
        }

        @Override public Uri resolveReportedUri(Uri uri) {
            return track;
        }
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

    @Override public void onTimelineChanged(Timeline timeline, int reason) {
        if (!restoring && reason == Player.TIMELINE_CHANGE_REASON_PLAYLIST_CHANGED) {
            restoreAllowed = false;
            saveQueue(timeline);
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
        if (events.containsAny(Player.EVENT_MEDIA_ITEM_TRANSITION, Player.EVENT_POSITION_DISCONTINUITY,
                Player.EVENT_SHUFFLE_MODE_ENABLED_CHANGED, Player.EVENT_IS_PLAYING_CHANGED,
                Player.EVENT_PLAY_WHEN_READY_CHANGED, Player.EVENT_PLAYBACK_STATE_CHANGED)) {
            checkpoint();
        }
    }

    private void restoreQueue() {
        SNAPSHOTS.execute(() -> {
            try {
                String connectionRevision = store.revision();
                Navidrome account = store.load();
                if (account == null) return;
                QueueStore.Queue saved = queueStore.load(account.identity);
                if (saved == null) return;
                ArrayList<MediaItem> items = new ArrayList<>(saved.tracks().size());
                for (QueueStore.Track track : saved.tracks()) {
                    items.add(MusicTrack.resolve(MusicTrack.item(account.identity, track.id(),
                            track.title(), track.artist(), track.album())));
                }
                handler.post(() -> {
                    if (Objects.equals(connectionRevision, store.revision())) restoreQueue(saved, items);
                });
            } catch (Exception ignored) {
                // Older or damaged snapshots do not affect playback.
            }
        });
    }

    private void restoreQueue(QueueStore.Queue saved, List<MediaItem> items) {
        if (destroyed || !restoreAllowed || player.getMediaItemCount() != 0) return;
        restoring = true;
        restoreAllowed = false;
        QueueStore.Cursor cursor = saved.cursor();
        int index = cursor.ended() ? (cursor.shuffled() ? saved.shuffleOrder()[0] : 0) : cursor.index();
        try {
            player.setMediaItems(items, index, cursor.ended() ? 0 : cursor.position());
            player.setShuffleOrder(new ShuffleOrder.DefaultShuffleOrder(saved.shuffleOrder(), System.nanoTime()));
            player.setShuffleModeEnabled(cursor.shuffled());
            queueRevision = cursor.revision();
            lastCursor = cursor;
            if (!cursor.ended()) {
                accumulated = cursor.listened();
                startedAt = cursor.startedAt();
                reported = cursor.reported();
            }
        } finally {
            restoring = false;
        }
    }

    private void saveQueue(Timeline timeline) {
        if (timeline.isEmpty()) {
            queueRevision = null;
            lastCursor = null;
            handler.removeCallbacks(checkpoint);
            SNAPSHOTS.execute(() -> {
                try {
                    queueStore.clear();
                } catch (IOException ignored) {
                    // The active queue has already been cleared.
                }
            });
            return;
        }
        MediaItem current = player.getCurrentMediaItem();
        Uri uri = current == null ? null : current.requestMetadata.mediaUri;
        if (uri == null || uri.getAuthority() == null) return;
        String account = uri.getAuthority();
        queueRevision = UUID.randomUUID().toString();
        int index = player.getCurrentMediaItemIndex();
        // Media3 can emit the playlist event before the track transition listener.
        long position = Math.max(0, player.getCurrentPosition());
        QueueStore.Cursor initial = new QueueStore.Cursor(queueRevision, index, position,
                player.getShuffleModeEnabled(), false, 0, System.currentTimeMillis(), false);
        lastCursor = initial;
        SNAPSHOTS.execute(() -> {
            int size = timeline.getWindowCount();
            ArrayList<QueueStore.Track> tracks = new ArrayList<>(size);
            Timeline.Window window = new Timeline.Window();
            for (int i = 0; i < size; i++) {
                tracks.add(MusicTrack.describe(timeline.getWindow(i, window).mediaItem));
            }
            try {
                queueStore.save(new QueueStore.Queue(account, tracks, MusicTrack.shuffledIndices(timeline), initial));
            } catch (IOException ignored) {
                // Playback stays available when local storage is unavailable.
            }
        });
    }

    private void checkpoint() {
        handler.removeCallbacks(checkpoint);
        if (restoring || queueRevision == null || player.getCurrentMediaItem() == null) return;
        saveElapsed();
        QueueStore.Cursor cursor = new QueueStore.Cursor(queueRevision, player.getCurrentMediaItemIndex(),
                Math.max(0, player.getCurrentPosition()), player.getShuffleModeEnabled(),
                player.getPlaybackState() == Player.STATE_ENDED, accumulated, startedAt, reported);
        if (!cursor.equals(lastCursor)) {
            lastCursor = cursor;
            SNAPSHOTS.execute(() -> {
                try {
                    queueStore.saveCursor(cursor);
                } catch (IOException ignored) {
                    // Resume can fall back to the last saved position.
                }
            });
        }
        if (player.isPlaying()) handler.postDelayed(checkpoint, CHECKPOINT_MS);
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
        destroyed = true;
        checkpoint();
        handler.removeCallbacksAndMessages(null);
        player.removeListener(this);
        session.release();
        player.release();
        reports.shutdown();
        super.onDestroy();
    }
}
