package es.mmusic.android;

import android.app.PendingIntent;
import android.content.Intent;
import android.content.SharedPreferences;
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.util.LruCache;

import androidx.annotation.OptIn;
import androidx.media3.common.AudioAttributes;
import androidx.media3.common.C;
import androidx.media3.common.MediaItem;
import androidx.media3.common.PlaybackException;
import androidx.media3.common.Player;
import androidx.media3.common.Timeline;
import androidx.media3.common.util.UnstableApi;
import androidx.media3.exoplayer.DefaultLoadControl;
import androidx.media3.exoplayer.ExoPlayer;
import androidx.media3.exoplayer.source.ProgressiveMediaSource;
import androidx.media3.exoplayer.source.ShuffleOrder;
import androidx.media3.exoplayer.upstream.DefaultLoadErrorHandlingPolicy;
import androidx.media3.datasource.DataSource;
import androidx.media3.datasource.DataSpec;
import androidx.media3.datasource.DefaultHttpDataSource;
import androidx.media3.datasource.HttpDataSource;
import androidx.media3.datasource.ResolvingDataSource;
import androidx.media3.session.DefaultMediaNotificationProvider;
import androidx.media3.session.LibraryResult;
import androidx.media3.session.MediaConstants;
import androidx.media3.session.MediaLibraryService;
import androidx.media3.session.MediaSession;
import androidx.media3.session.SessionCommand;
import androidx.media3.session.SessionError;
import androidx.media3.session.SessionResult;

import com.google.common.collect.ImmutableList;
import com.google.common.util.concurrent.Futures;
import com.google.common.util.concurrent.ListenableFuture;
import com.google.common.util.concurrent.SettableFuture;

import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;

@OptIn(markerClass = UnstableApi.class)
public final class PlaybackService extends MediaLibraryService implements Player.Listener {
    static final SessionCommand SET_SLEEP_TIMER = new SessionCommand("es.mmusic.android.SET_SLEEP_TIMER", Bundle.EMPTY);
    // Clears the player and deletes the server's local data, after any queue or history write still pending.
    static final SessionCommand FORGET_SERVER = new SessionCommand("es.mmusic.android.FORGET_SERVER", Bundle.EMPTY);
    static final String TIMER_MINUTES = "timer_minutes";
    static final String TIMER_DEADLINE = "timer_deadline";
    // Pause when the current song ends, instead of after a number of minutes.
    static final String TIMER_END_OF_TRACK = "timer_end_of_track";
    private static final long CHECKPOINT_MS = 60_000;
    /** Android Auto and Android Automotive, which browse the library besides this app. */
    private static final Set<String> CAR_BROWSERS = Set.of(
            "com.google.android.projection.gearhead", "com.android.car.media", "com.android.car.carlauncher");
    private static final ExecutorService SNAPSHOTS = new ThreadPoolExecutor(
            0, 1, 30, TimeUnit.SECONDS, new LinkedBlockingQueue<>());
    // Both the activity and the service run on the main thread of the same process.
    private static PlaybackService activeService;

    private final Handler handler = new Handler(Looper.getMainLooper());
    private final ExecutorService reports = Executors.newSingleThreadExecutor();
    // Library requests from the car wait on Navidrome, never on the main thread; two at a time keep a slow list
    // from holding up the next screen.
    private final ThreadPoolExecutor library = new ThreadPoolExecutor(
            2, 2, 30, TimeUnit.SECONDS, new LinkedBlockingQueue<>());
    private final QueueWrites queueWrites = new QueueWrites(SNAPSHOTS);
    private final Runnable reportThreshold = this::checkReport;
    private final Runnable checkpoint = this::checkpoint;
    private final SleepTimer sleepTimer = new SleepTimer();
    private final Runnable sleepTimerCheck = this::checkSleepTimer;
    private final Runnable persistPlaylist = this::persistPlaylist;
    private final Runnable checkMeteredPlayback = this::updateMeteredPlayback;
    private final LruCache<Uri, Integer> streamBitRates = new LruCache<>(8);
    private final SharedPreferences.OnSharedPreferenceChangeListener dataSettings =
            (preferences, key) -> scheduleMeteredCheck();
    private final ConnectivityManager.NetworkCallback playbackNetwork = new ConnectivityManager.NetworkCallback() {
        @Override public void onCapabilitiesChanged(Network network, NetworkCapabilities capabilities) {
            scheduleMeteredCheck();
        }
    };
    // After a network error, the first network that comes back retries the song once by itself.
    // Only a network other than the one that failed counts, so a server that is down is not retried in a loop.
    private final ConnectivityManager.NetworkCallback recoveredNetwork = new ConnectivityManager.NetworkCallback() {
        @Override public void onAvailable(Network network) {
            if (!network.equals(failedNetwork)) retryAfterNetworkError();
        }

        @Override public void onLost(Network network) {
            if (network.equals(failedNetwork)) failedNetwork = null;
        }
    };
    private boolean awaitingNetwork;
    private Network failedNetwork;
    private final SettableFuture<Void> queueRestored = SettableFuture.create();
    private QueueStore queueStore;
    private ListeningHistory listeningHistory;
    private String queueRevision;
    private volatile boolean restoreAllowed = true;
    private boolean restoring, destroyed, playlistDirty;
    private QueueStore.Cursor lastCursor;
    private ExoPlayer player;
    private MediaLibrarySession session;
    private MediaLibraryTree tree;
    // The last search from the car, so that its pages do not ask Navidrome again.
    private String searchQuery;
    private List<MediaItem> searchResults;
    private QueueStore.Track song;
    private String songAccount;
    private long songDuration;
    private ConnectionStore store;
    private DataUsage dataUsage;
    private ConnectivityManager connectivity;
    private boolean watchingNetwork;
    private PlaybackArtwork artwork;
    private long startedAt, accumulated, playingSince = -1;
    private boolean reported;

    static boolean hasLiveQueue(String account) {
        MediaItem current = activeService == null ? null : activeService.player.getCurrentMediaItem();
        Uri track = current == null ? null : current.requestMetadata.mediaUri;
        return track != null && account.equals(track.getAuthority());
    }

    static void checkSavedQueue(QueueStore store, String account, Consumer<Boolean> complete) {
        // Check after any pending write from the previous service instance.
        SNAPSHOTS.execute(() -> complete.accept(store.hasSavedQueue(account)));
    }

    @Override public void onCreate() {
        super.onCreate();
        store = new ConnectionStore(this);
        dataUsage = new DataUsage(this);
        connectivity = getSystemService(ConnectivityManager.class);
        Path localFiles = getNoBackupFilesDir().toPath();
        queueStore = new QueueStore(localFiles);
        listeningHistory = new ListeningHistory(localFiles);
        tree = new MediaLibraryTree(store, getPackageName());
        library.allowCoreThreadTimeOut(true);
        artwork = new PlaybackArtwork(new ArtworkDiskCache(getCacheDir().toPath().resolve("artwork")), store, dataUsage);
        DefaultHttpDataSource.Factory http = new DefaultHttpDataSource.Factory()
                .setUserAgent("MMusic/1.0")
                .setConnectTimeoutMs(8_000)
                .setReadTimeoutMs(12_000);
        DataSource.Factory sources = () -> new ResolvingDataSource(http.createDataSource(), new StreamResolver());
        // Fill one to two minutes ahead and then let the radio sleep: fewer wake-ups on mobile data and room to
        // ride out a change of network. 16 MB holds two minutes up to about 1 Mb/s, enough for lossless streams.
        DefaultLoadControl buffers = new DefaultLoadControl.Builder()
                .setBufferDurationsMs(60_000, 120_000, 1_000, 2_500)
                .setTargetBufferBytes(16 * 1024 * 1024)
                .build();
        AudioAttributes audio = new AudioAttributes.Builder().setUsage(C.USAGE_MEDIA)
                .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC).build();
        ProgressiveMediaSource.Factory media = new ProgressiveMediaSource.Factory(sources)
                .setLoadErrorHandlingPolicy(new DefaultLoadErrorHandlingPolicy() {
                    @Override public long getRetryDelayMsFor(LoadErrorInfo error) {
                        if (error.exception instanceof HttpDataSource.InvalidResponseCodeException response) {
                            int status = response.responseCode;
                            if (StreamRetry.serverBusy(status)) {
                                long delay = StreamRetry.delay(error.errorCount, response.headerFields,
                                        System.currentTimeMillis());
                                return delay == StreamRetry.STOP ? C.TIME_UNSET : delay;
                            }
                            if (status >= 400 && status < 500 && status != 408) return C.TIME_UNSET;
                        }
                        return super.getRetryDelayMsFor(error);
                    }
                });
        player = new ExoPlayer.Builder(this)
                .setMediaSourceFactory(media)
                .setLoadControl(buffers)
                .setAudioAttributes(audio, true)
                .setHandleAudioBecomingNoisy(true)
                .setWakeMode(C.WAKE_MODE_NETWORK)
                .build();
        player.addListener(this);

        // The status bar and the notification show the app's note, not Media3's generic play symbol.
        DefaultMediaNotificationProvider notifications = new DefaultMediaNotificationProvider.Builder(this).build();
        notifications.setSmallIcon(R.drawable.ic_note);
        setMediaNotificationProvider(notifications);

        Intent intent = new Intent(this, MainActivity.class).setFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP);
        PendingIntent open = PendingIntent.getActivity(this, 0, intent, PendingIntent.FLAG_IMMUTABLE);
        session = new MediaLibrarySession.Builder(this, player, new MediaLibrarySession.Callback() {
                    @Override public MediaSession.ConnectionResult onConnect(
                            MediaSession session, MediaSession.ControllerInfo controller) {
                        if (!isOwnController(controller)) {
                            return MediaLibrarySession.Callback.super.onConnect(session, controller);
                        }
                        return new MediaSession.ConnectionResult.AcceptedResultBuilder(session)
                                .setAvailableSessionCommands(MediaSession.ConnectionResult.DEFAULT_SESSION_AND_LIBRARY_COMMANDS
                                        .buildUpon().add(QueueCommand.INSERT).add(QueueCommand.MOVE)
                                        .add(SET_SLEEP_TIMER).add(FORGET_SERVER).build())
                                .build();
                    }

                    @Override public ListenableFuture<SessionResult> onCustomCommand(
                            MediaSession session, MediaSession.ControllerInfo controller, SessionCommand command,
                            Bundle args) {
                        boolean move = QueueCommand.MOVE.equals(command);
                        boolean forget = FORGET_SERVER.equals(command);
                        if (!move && !forget && !QueueCommand.INSERT.equals(command) && !SET_SLEEP_TIMER.equals(command)) {
                            return MediaLibrarySession.Callback.super.onCustomCommand(session, controller, command, args);
                        }
                        if (!isOwnController(controller)) {
                            return Futures.immediateFuture(new SessionResult(SessionError.ERROR_PERMISSION_DENIED));
                        }
                        if (SET_SLEEP_TIMER.equals(command)) {
                            return Futures.immediateFuture(args.getBoolean(TIMER_END_OF_TRACK)
                                    ? setEndOfTrackTimer() : setSleepTimer(args.getInt(TIMER_MINUTES, -1)));
                        }
                        if (forget) return forgetServer();
                        if (move) return Futures.immediateFuture(moveTrack(args));
                        return Futures.transform(Futures.nonCancellationPropagating(queueRestored),
                                ignored -> insertTrack(args), runnable -> handler.post(runnable));
                    }

                    @Override public ListenableFuture<List<MediaItem>> onAddMediaItems(
                            MediaSession session, MediaSession.ControllerInfo controller, List<MediaItem> items) {
                        if (!isOwnController(controller) || fromTree(items)) {
                            if (!mayBrowse(controller)) return Futures.immediateFailedFuture(new SecurityException());
                            return fromLibrary(() -> {
                                ArrayList<MediaItem> added = new ArrayList<>();
                                for (MediaItem item : items) added.addAll(tree.add(item.mediaId));
                                if (added.isEmpty()) throw new IOException("Nothing to add");
                                return added;
                            });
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

                    @Override public ListenableFuture<MediaSession.MediaItemsWithStartPosition> onSetMediaItems(
                            MediaSession session, MediaSession.ControllerInfo controller, List<MediaItem> items,
                            int startIndex, long startPositionMs) {
                        if (isOwnController(controller) && !fromTree(items)) {
                            return MediaLibrarySession.Callback.super.onSetMediaItems(
                                    session, controller, items, startIndex, startPositionMs);
                        }
                        if (!mayBrowse(controller) || items.isEmpty()) {
                            return Futures.immediateFailedFuture(new SecurityException());
                        }
                        // The car sends what was tapped, or a voice search: the queue is built here from Navidrome.
                        MediaItem chosen = items.get(startIndex >= 0 && startIndex < items.size() ? startIndex : 0);
                        String query = chosen.requestMetadata.searchQuery;
                        return fromLibrary(() -> {
                            MediaSession.MediaItemsWithStartPosition queue = chosen.mediaId.isEmpty() && query != null
                                    ? tree.playSearch(query) : tree.play(chosen.mediaId);
                            if (queue == null) throw new IOException("Nothing to play");
                            return queue;
                        });
                    }

                    @Override public ListenableFuture<LibraryResult<MediaItem>> onGetLibraryRoot(
                            MediaLibrarySession session, MediaSession.ControllerInfo controller,
                            LibraryParams params) {
                        if (!mayBrowse(controller)) {
                            return Futures.immediateFuture(LibraryResult.ofError(SessionError.ERROR_PERMISSION_DENIED));
                        }
                        // Recent songs for the system to offer after a restart are not kept by this app.
                        if (params != null && params.isRecent) {
                            return Futures.immediateFuture(LibraryResult.ofError(SessionError.ERROR_NOT_SUPPORTED));
                        }
                        Bundle style = new Bundle();
                        style.putInt(MediaConstants.EXTRAS_KEY_CONTENT_STYLE_BROWSABLE,
                                MediaConstants.EXTRAS_VALUE_CONTENT_STYLE_LIST_ITEM);
                        style.putInt(MediaConstants.EXTRAS_KEY_CONTENT_STYLE_PLAYABLE,
                                MediaConstants.EXTRAS_VALUE_CONTENT_STYLE_LIST_ITEM);
                        LibraryParams rootParams = new LibraryParams.Builder().setExtras(style).build();
                        return Futures.immediateFuture(LibraryResult.ofItem(tree.root(), rootParams));
                    }

                    @Override public ListenableFuture<LibraryResult<MediaItem>> onGetItem(
                            MediaLibrarySession session, MediaSession.ControllerInfo controller, String mediaId) {
                        if (!mayBrowse(controller)) {
                            return Futures.immediateFuture(LibraryResult.ofError(SessionError.ERROR_PERMISSION_DENIED));
                        }
                        MediaItem item = tree.staticItem(mediaId);
                        return Futures.immediateFuture(item == null
                                ? LibraryResult.ofError(SessionError.ERROR_NOT_SUPPORTED)
                                : LibraryResult.ofItem(item, null));
                    }

                    @Override public ListenableFuture<LibraryResult<ImmutableList<MediaItem>>> onGetChildren(
                            MediaLibrarySession session, MediaSession.ControllerInfo controller, String parentId,
                            int page, int pageSize, LibraryParams params) {
                        return browse(controller, () -> LibraryResult.ofItemList(
                                LibraryIds.page(tree.children(parentId), page, pageSize), null));
                    }

                    @Override public ListenableFuture<LibraryResult<Void>> onSearch(
                            MediaLibrarySession session, MediaSession.ControllerInfo controller, String query,
                            LibraryParams params) {
                        return browse(controller, () -> {
                            List<MediaItem> found = search(query);
                            handler.post(() -> {
                                if (!destroyed) session.notifySearchResultChanged(controller, query, found.size(), params);
                            });
                            return LibraryResult.ofVoid();
                        });
                    }

                    @Override public ListenableFuture<LibraryResult<ImmutableList<MediaItem>>> onGetSearchResult(
                            MediaLibrarySession session, MediaSession.ControllerInfo controller, String query,
                            int page, int pageSize, LibraryParams params) {
                        return browse(controller, () -> LibraryResult.ofItemList(
                                LibraryIds.page(search(query), page, pageSize), null));
                    }
                })
                .setSessionActivity(open)
                .setBitmapLoader(artwork)
                .build();
        activeService = this;
        dataUsage.observeChanges(dataSettings);
        restoreQueue();
    }

    /** This app, the car screens, and controllers the user trusts with their media, such as Bluetooth. */
    private boolean mayBrowse(MediaSession.ControllerInfo controller) {
        return isOwnController(controller) || controller.isTrusted()
                || CAR_BROWSERS.contains(controller.getPackageName());
    }

    /** Items that name a place in the library tree instead of carrying the app's own track URIs. */
    private static boolean fromTree(List<MediaItem> items) {
        for (MediaItem item : items) if (item.requestMetadata.mediaUri != null) return false;
        return !items.isEmpty();
    }

    private synchronized List<MediaItem> search(String query) throws IOException {
        // Keyed by the saved connection too, so results never outlive the server they came from.
        String key = store.revision() + "\n" + query;
        if (key.equals(searchQuery)) return searchResults;
        List<MediaItem> found = tree.search(query);
        searchQuery = key;
        searchResults = found;
        return found;
    }

    /** A library request answered off the main thread, and on it, as the session expects. */
    private <V> ListenableFuture<LibraryResult<V>> browse(
            MediaSession.ControllerInfo controller, Callable<LibraryResult<V>> work) {
        if (!mayBrowse(controller)) {
            return Futures.immediateFuture(LibraryResult.ofError(SessionError.ERROR_PERMISSION_DENIED));
        }
        SettableFuture<LibraryResult<V>> result = SettableFuture.create();
        try {
            library.execute(() -> {
                LibraryResult<V> answer;
                try {
                    answer = work.call();
                } catch (MediaLibraryTree.NotConnected e) {
                    answer = LibraryResult.ofError(new SessionError(SessionError.ERROR_SESSION_AUTHENTICATION_EXPIRED,
                            "Abre MMusic en el móvil y conecta tu servidor de Navidrome."));
                } catch (IllegalArgumentException e) {
                    answer = LibraryResult.ofError(SessionError.ERROR_BAD_VALUE);
                } catch (Exception e) {
                    answer = LibraryResult.ofError(new SessionError(SessionError.ERROR_IO,
                            "No se pudo conectar con Navidrome."));
                }
                LibraryResult<V> done = answer;
                handler.post(() -> result.set(done));
            });
        } catch (RejectedExecutionException closing) {
            result.set(LibraryResult.ofError(SessionError.ERROR_SESSION_DISCONNECTED));
        }
        return result;
    }

    /** Songs chosen in the car, read from Navidrome off the main thread and handed to the player on it. */
    private <V> ListenableFuture<V> fromLibrary(Callable<V> work) {
        SettableFuture<V> result = SettableFuture.create();
        try {
            library.execute(() -> {
                try {
                    V value = work.call();
                    handler.post(() -> {
                        restoreAllowed = false;
                        result.set(value);
                    });
                } catch (Exception e) {
                    handler.post(() -> result.setException(e));
                }
            });
        } catch (RejectedExecutionException closing) {
            result.setException(closing);
        }
        return result;
    }

    private ListenableFuture<SessionResult> forgetServer() {
        restoreAllowed = false;
        clearSleepTimer();
        // The song playing now is neither scrobbled nor added to the history that is about to be deleted.
        reported = true;
        song = null;
        songAccount = null;
        player.stop();
        player.clearMediaItems();
        handler.removeCallbacks(persistPlaylist);
        persistPlaylist();
        SettableFuture<SessionResult> result = SettableFuture.create();
        // Queue and history writes run on SNAPSHOTS in order, so none can bring a file back after this.
        SNAPSHOTS.execute(() -> {
            try {
                LocalData.forget(this);
                result.set(new SessionResult(SessionResult.RESULT_SUCCESS));
            } catch (Exception e) {
                result.set(new SessionResult(SessionError.ERROR_IO));
            }
        });
        return result;
    }

    private SessionResult setSleepTimer(int minutes) {
        if (minutes < 0 || minutes > SleepTimer.MAX_MINUTES
                || (minutes > 0 && player.getCurrentMediaItem() == null)) {
            return new SessionResult(SessionError.ERROR_BAD_VALUE);
        }
        sleepTimer.set(minutes, SystemClock.elapsedRealtime());
        // A timer in minutes replaces one at the end of the song, and «Desactivar» (0) clears both.
        player.setPauseAtEndOfMediaItems(false);
        publishSleepTimer();
        checkSleepTimer();
        return new SessionResult(SessionResult.RESULT_SUCCESS);
    }

    private SessionResult setEndOfTrackTimer() {
        if (player.getCurrentMediaItem() == null) return new SessionResult(SessionError.ERROR_BAD_VALUE);
        sleepTimer.set(0, SystemClock.elapsedRealtime());
        handler.removeCallbacks(sleepTimerCheck);
        player.setPauseAtEndOfMediaItems(true);
        publishSleepTimer();
        return new SessionResult(SessionResult.RESULT_SUCCESS);
    }

    private void publishSleepTimer() {
        Bundle extras = new Bundle(session.getSessionExtras());
        if (sleepTimer.deadline() == 0) extras.remove(TIMER_DEADLINE);
        else extras.putLong(TIMER_DEADLINE, sleepTimer.deadline());
        if (player.getPauseAtEndOfMediaItems()) extras.putBoolean(TIMER_END_OF_TRACK, true);
        else extras.remove(TIMER_END_OF_TRACK);
        session.setSessionExtras(extras);
    }

    @Override public void onPlayerErrorChanged(PlaybackException error) {
        awaitNetwork(error != null && (error.errorCode == PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED
                || error.errorCode == PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT));
    }

    private void awaitNetwork(boolean await) {
        if (connectivity == null || await == awaitingNetwork) return;
        if (await) {
            failedNetwork = connectivity.getActiveNetwork();
            connectivity.registerDefaultNetworkCallback(recoveredNetwork, handler);
        }
        else connectivity.unregisterNetworkCallback(recoveredNetwork);
        awaitingNetwork = await;
    }

    private void retryAfterNetworkError() {
        if (destroyed || !awaitingNetwork || player.getPlayerError() == null) return;
        awaitNetwork(false);
        player.prepare();
    }

    @Override public void onPlayWhenReadyChanged(boolean playWhenReady, int reason) {
        // The song ended and the player paused for the timer: it has done its job, so the next song plays normally.
        if (reason == Player.PLAY_WHEN_READY_CHANGE_REASON_END_OF_MEDIA_ITEM && player.getPauseAtEndOfMediaItems()) {
            player.setPauseAtEndOfMediaItems(false);
            publishSleepTimer();
        }
    }

    private void checkSleepTimer() {
        handler.removeCallbacks(sleepTimerCheck);
        long now = SystemClock.elapsedRealtime();
        if (sleepTimer.expire(now)) {
            player.pause();
            publishSleepTimer();
        } else if (sleepTimer.deadline() != 0) {
            handler.postDelayed(sleepTimerCheck, sleepTimer.remaining(now));
        }
    }

    private void clearSleepTimer() {
        if (sleepTimer.deadline() != 0 || player.getPauseAtEndOfMediaItems()) setSleepTimer(0);
    }

    private SessionResult insertTrack(Bundle args) {
        String account = args.getString("account");
        String id = args.getString("id");
        MediaItem current = player.getCurrentMediaItem();
        Uri currentUri = current == null ? null : current.requestMetadata.mediaUri;
        if (id == null || id.isEmpty() || account == null
                || (currentUri != null && !account.equals(currentUri.getAuthority()))) {
            return new SessionResult(SessionError.ERROR_BAD_VALUE);
        }
        MediaItem track = MusicTrack.playableItem(account, id, args.getString("title", ""),
                args.getString("artist", ""), args.getString("album", ""), args.getString("cover", ""),
                args.getString("albumId", ""), args.getString("artistId", ""), Math.max(0, args.getInt("seconds")));
        int count = player.getMediaItemCount();
        int after = args.getBoolean("next") && count > 0 ? player.getCurrentMediaItemIndex() : C.INDEX_UNSET;
        int insertion = after == C.INDEX_UNSET ? count : after + 1;
        int[] order = player.getShuffleModeEnabled()
                ? QueueOrder.insert(MusicTrack.shuffledIndices(player.getCurrentTimeline()), insertion, after) : null;
        if (count == 0) player.setPlayWhenReady(false);
        player.addMediaItem(insertion, track);
        if (order != null) player.setShuffleOrder(new ShuffleOrder.DefaultShuffleOrder(order, System.nanoTime()));
        return new SessionResult(SessionResult.RESULT_SUCCESS);
    }

    private SessionResult moveTrack(Bundle args) {
        int track = args.getInt("index", C.INDEX_UNSET);
        int current = player.getCurrentMediaItemIndex();
        if (track < 0 || track >= player.getMediaItemCount() || current < 0) {
            return new SessionResult(SessionError.ERROR_BAD_VALUE);
        }
        Uri uri = player.getMediaItemAt(track).requestMetadata.mediaUri;
        if (uri == null || !uri.toString().equals(args.getString("track"))) {
            return new SessionResult(SessionError.ERROR_BAD_VALUE);
        }
        // Up, down and «after the current one» follow the order the queue plays in, shuffled or not.
        boolean shuffle = player.getShuffleModeEnabled();
        int[] order = shuffle ? MusicTrack.shuffledIndices(player.getCurrentTimeline()) : new int[player.getMediaItemCount()];
        if (!shuffle) for (int index = 0; index < order.length; index++) order[index] = index;
        int position = QueueOrder.target(order, track, current, args.getInt("where", -1));
        if (position == -1) return new SessionResult(SessionError.ERROR_BAD_VALUE);
        if (shuffle) {
            QueueOrder.move(order, track, position);
            player.setShuffleOrder(new ShuffleOrder.DefaultShuffleOrder(order, System.nanoTime()));
        } else if (position != track) {
            player.moveMediaItem(track, position);
        }
        return new SessionResult(SessionResult.RESULT_SUCCESS);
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
                streamBitRates.put(track, maxBitRate);
            }
            return spec.withUri(Uri.parse(api.stream(id, maxBitRate)));
        }

        @Override public Uri resolveReportedUri(Uri uri) {
            return track;
        }
    }

    private void scheduleMeteredCheck() {
        handler.removeCallbacks(checkMeteredPlayback);
        handler.post(checkMeteredPlayback);
    }

    private void updateMeteredPlayback() {
        if (destroyed) return;
        int state = player.getPlaybackState();
        boolean active = player.getPlayWhenReady() && (state == Player.STATE_READY || state == Player.STATE_BUFFERING);
        watchPlaybackNetwork(active && dataUsage.active());
        if (!watchingNetwork || !player.isCurrentMediaItemSeekable()) return;

        MediaItem current = player.getCurrentMediaItem();
        Uri track = current == null ? null : current.requestMetadata.mediaUri;
        if (track == null) return;
        Integer opened = streamBitRates.get(track);
        int limit = dataUsage.streamBitRate();
        if (limit == 0 || opened == null || opened != 0 && opened <= limit) return;

        // A new media period applies the new limit without mixing byte ranges from different encodings.
        streamBitRates.remove(track);
        player.stop();
        player.prepare();
    }

    private void watchPlaybackNetwork(boolean watch) {
        if (connectivity == null || watch == watchingNetwork) return;
        if (watch) connectivity.registerDefaultNetworkCallback(playbackNetwork, handler);
        else connectivity.unregisterNetworkCallback(playbackNetwork);
        watchingNetwork = watch;
    }

    @Override public MediaLibrarySession onGetSession(MediaSession.ControllerInfo controllerInfo) {
        return session;
    }

    @Override public void onMediaItemTransition(MediaItem item, int reason) {
        saveElapsed();
        submitIfEligible();
        if (item == null) clearSleepTimer();
        song = item == null ? null : MusicTrack.describe(item);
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
        if (playing && sleepTimer.deadline() != 0) checkSleepTimer();
        checkReport();
    }

    @Override public void onPlaybackStateChanged(int state) {
        if (state == Player.STATE_ENDED) {
            clearSleepTimer();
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
            playlistDirty = true;
            handler.removeCallbacks(persistPlaylist);
            handler.post(persistPlaylist);
        }
    }

    @Override public void onEvents(Player current, Player.Events events) {
        if (events.containsAny(Player.EVENT_PLAY_WHEN_READY_CHANGED, Player.EVENT_PLAYBACK_STATE_CHANGED,
                Player.EVENT_MEDIA_ITEM_TRANSITION, Player.EVENT_TIMELINE_CHANGED)) {
            scheduleMeteredCheck();
        }
        if (song != null && events.contains(Player.EVENT_TIMELINE_CHANGED)) {
            long duration = current.getDuration();
            if (duration > 0) {
                songDuration = duration;
                checkReport();
            }
        }
        if (events.containsAny(Player.EVENT_MEDIA_ITEM_TRANSITION, Player.EVENT_POSITION_DISCONTINUITY,
                Player.EVENT_SHUFFLE_MODE_ENABLED_CHANGED, Player.EVENT_REPEAT_MODE_CHANGED,
                Player.EVENT_IS_PLAYING_CHANGED,
                Player.EVENT_PLAY_WHEN_READY_CHANGED, Player.EVENT_PLAYBACK_STATE_CHANGED)) {
            checkpoint();
        }
    }

    private void restoreQueue() {
        SNAPSHOTS.execute(() -> {
            try {
                if (!restoreAllowed) return;
                String connectionRevision = store.revision();
                Navidrome account = store.load();
                QueueStore.Queue saved = account == null ? null : queueStore.load(account.identity);
                if (saved != null && restoreAllowed) {
                    ArrayList<MediaItem> items = new ArrayList<>(saved.tracks().size());
                    for (QueueStore.Track track : saved.tracks()) {
                        if (!restoreAllowed) return;
                        items.add(MusicTrack.playableItem(account.identity, track.id(),
                                track.title(), track.artist(), track.album(), track.cover(), track.albumId(),
                                track.artistId(), track.seconds()));
                    }
                    handler.post(() -> {
                        if (Objects.equals(connectionRevision, store.revision())) restoreQueue(saved, items);
                    });
                }
            } catch (Exception ignored) {
                // Older or damaged snapshots do not affect playback.
            } finally {
                handler.post(() -> queueRestored.set(null));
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
            player.setRepeatMode(cursor.repeatMode());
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

    private void persistPlaylist() {
        if (!playlistDirty) return;
        playlistDirty = false;
        saveQueue(player.getCurrentTimeline());
        checkpoint();
    }

    private void saveQueue(Timeline timeline) {
        int size = timeline.getWindowCount();
        if (size == 0 || size > QueueStore.MAX_TRACKS) {
            queueRevision = null;
            lastCursor = null;
            handler.removeCallbacks(checkpoint);
            queueWrites.savePlaylist(() -> {
                try {
                    queueStore.clear();
                } catch (IOException ignored) {
                    // Clearing local storage does not affect the active player.
                }
            });
            return;
        }
        MediaItem current = player.getCurrentMediaItem();
        Uri uri = current == null ? null : current.requestMetadata.mediaUri;
        if (uri == null || uri.getAuthority() == null) return;
        String account = uri.getAuthority();
        queueRevision = UUID.randomUUID().toString();
        saveElapsed();
        QueueStore.Cursor initial = playbackCursor();
        lastCursor = initial;
        queueWrites.savePlaylist(() -> {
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
        if (restoring || playlistDirty || queueRevision == null || player.getCurrentMediaItem() == null) return;
        saveElapsed();
        QueueStore.Cursor cursor = playbackCursor();
        if (!cursor.equals(lastCursor)) {
            lastCursor = cursor;
            queueWrites.saveCursor(() -> {
                try {
                    queueStore.saveCursor(cursor);
                } catch (IOException ignored) {
                    // Resume can fall back to the last saved position.
                }
            });
        }
        if (player.isPlaying()) handler.postDelayed(checkpoint, CHECKPOINT_MS);
    }

    private QueueStore.Cursor playbackCursor() {
        return new QueueStore.Cursor(queueRevision, player.getCurrentMediaItemIndex(),
                Math.max(0, player.getCurrentPosition()), player.getShuffleModeEnabled(),
                player.getPlaybackState() == Player.STATE_ENDED, accumulated, startedAt, reported,
                player.getRepeatMode());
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
        boolean wasReported = reported;
        submitIfEligible();
        if (!wasReported && reported) checkpoint();
        scheduleReport();
    }

    private long threshold() {
        return songDuration > 0 ? Math.min(120_000, songDuration / 2 + songDuration % 2) : 120_000;
    }

    private void scheduleReport() {
        handler.removeCallbacks(reportThreshold);
        if (song != null && !reported && playingSince >= 0) {
            long elapsed = accumulated + (SystemClock.elapsedRealtime() - playingSince);
            handler.postDelayed(reportThreshold, Math.max(1, threshold() - elapsed));
        }
    }

    private void submitIfEligible() {
        if (song == null || songAccount == null || reported || accumulated < threshold()) return;
        reported = true;
        QueueStore.Track track = song;
        String identity = songAccount;
        long time = startedAt;
        SNAPSHOTS.execute(() -> {
            try {
                listeningHistory.record(identity, track);
            } catch (IOException ignored) {
                // A history write failure does not interrupt playback.
            }
        });
        reports.execute(() -> {
            try {
                Navidrome api = accountFor(identity);
                if (api != null) api.scrobble(track.id(), time);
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
        dataUsage.stopObservingChanges(dataSettings);
        watchPlaybackNetwork(false);
        awaitNetwork(false);
        restoreAllowed = false;
        if (activeService == this) activeService = null;
        queueRestored.cancel(false);
        saveElapsed();
        submitIfEligible();
        persistPlaylist();
        checkpoint();
        handler.removeCallbacksAndMessages(null);
        player.removeListener(this);
        session.release();
        artwork.close();
        player.release();
        reports.shutdown();
        library.shutdownNow();
        super.onDestroy();
    }

    /**
     * Whether a controller is this app. The package name is what the controller declares, so it is checked
     * against the calling UID, which the system fills in and another app cannot fake.
     */
    private boolean isOwnController(MediaSession.ControllerInfo controller) {
        return controller.getUid() == android.os.Process.myUid()
                && getPackageName().equals(controller.getPackageName());
    }
}
