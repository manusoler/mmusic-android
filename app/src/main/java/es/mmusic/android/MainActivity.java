package es.mmusic.android;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.InsetDrawable;
import android.graphics.drawable.LayerDrawable;
import android.graphics.drawable.RippleDrawable;
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.text.Editable;
import android.text.InputType;
import android.text.InputFilter;
import android.text.TextWatcher;
import android.text.TextUtils;
import android.util.LruCache;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewTreeObserver;
import android.view.WindowInsets;
import android.view.accessibility.AccessibilityNodeInfo;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodManager;
import android.widget.AbsListView;
import android.widget.BaseAdapter;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.GridView;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.PopupWindow;
import android.widget.ProgressBar;
import android.widget.RadioButton;
import android.widget.RadioGroup;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.SectionIndexer;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;

import androidx.media3.common.C;
import androidx.media3.common.MediaItem;
import androidx.media3.common.MediaMetadata;
import androidx.media3.common.PlaybackException;
import androidx.media3.common.Player;
import androidx.media3.common.Timeline;
import androidx.media3.datasource.HttpDataSource;
import androidx.media3.session.MediaController;
import androidx.media3.session.SessionResult;
import androidx.media3.session.SessionToken;

import com.google.common.util.concurrent.ListenableFuture;

import java.io.IOException;
import java.nio.file.Path;
import java.text.NumberFormat;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;

public final class MainActivity extends Activity {
    private static final int BACKGROUND = Color.rgb(16, 23, 25);
    private static final int SURFACE = Color.rgb(29, 42, 44);
    private static final int MUTED = Color.rgb(174, 193, 191);
    private static final int TEXT = Color.rgb(240, 248, 242);
    private static final int ACCENT = Color.rgb(201, 250, 121);
    private static final int ERROR = Color.rgb(255, 171, 158);
    private static final int[][] CONTROL_STATES = {{-android.R.attr.state_enabled}, {}};
    private static final int DIMMED = Color.rgb(100, 124, 122);
    // Selected segments get a tinted outline so they never compete with the primary action fill.
    private static final int SELECTED_FILL = Color.rgb(57, 75, 56);
    private static final int[][] BUTTON_STATES = {
            {-android.R.attr.state_enabled}, {android.R.attr.state_selected}, {}};
    private static final ColorStateList ICON_TINT = new ColorStateList(CONTROL_STATES, new int[] {DIMMED, TEXT});
    private static final ColorStateList PLAYBACK_MODE_TINT = new ColorStateList(
            new int[][] {{android.R.attr.state_selected}, {}}, new int[] {ACCENT, TEXT});
    private static final ColorStateList FAVORITE_TINT = new ColorStateList(CONTROL_STATES, new int[] {DIMMED, MUTED});
    private static final ColorStateList ACTIVE_FAVORITE_TINT = new ColorStateList(CONTROL_STATES, new int[] {MUTED, ACCENT});
    private static final View.AccessibilityDelegate BUTTON_ACCESSIBILITY = new View.AccessibilityDelegate() {
        @Override public void onInitializeAccessibilityNodeInfo(View view, AccessibilityNodeInfo info) {
            super.onInitializeAccessibilityNodeInfo(view, info);
            info.setClassName(android.widget.Button.class.getName());
        }
    };
    private static final long CACHE_MS = 5 * 60_000L;
    // The ranking walks the whole library, and plays change slowly: refresh it now and then, or by hand.
    private static final long RANK_CACHE_MS = 6 * 60 * 60_000L;
    private static final int PREFETCH_ITEMS = 8;
    private static final int SEARCH_DELAY_MS = 350;
    private static final int SEARCH_PAGE = 30;
    private static final int INLINE_QUEUE_SIZE = 64;
    private static final int QUEUE_ROW_MIN_HEIGHT_DP = 58;
    private static final int QUEUE_FAST_SCROLL_ROWS = 40;

    private enum Section {
        ALBUMS("Álbumes"), ARTISTS("Artistas"), FAVORITES("Favoritas"), RANK("Más oídas"), HISTORY("Recientes"),
        PLAYLISTS("Listas"), SEARCH("Buscar"), ALBUM("Álbum"), ARTIST("Artista"), PLAYLIST("Lista"),
        DISCOVERY("Canciones al azar"), SIMILAR("Canciones relacionadas"), GENRES("Géneros"),
        PLAYLIST_PICKER("Añadir a una lista");

        final String label;
        Section(String label) { this.label = label; }
    }

    private enum SearchFilter {
        ALL("Todo", null), SONGS("Canciones", Navidrome.Kind.SONG),
        ALBUMS("Álbumes", Navidrome.Kind.ALBUM), ARTISTS("Artistas", Navidrome.Kind.ARTIST);

        final String label;
        final Navidrome.Kind kind;

        SearchFilter(String label, Navidrome.Kind kind) {
            this.label = label;
            this.kind = kind;
        }
    }

    private enum FavoriteTab {
        SONGS(Navidrome.Kind.SONG, "Canciones", "Pulsa el corazón de una canción para añadirla a tus favoritas."),
        ALBUMS(Navidrome.Kind.ALBUM, "Álbumes", "Pulsa el corazón en la ficha de un álbum para guardarlo aquí."),
        ARTISTS(Navidrome.Kind.ARTIST, "Artistas", "Pulsa el corazón en la ficha de un artista para guardarlo aquí.");

        final Navidrome.Kind kind;
        final String label, emptyMessage;

        FavoriteTab(Navidrome.Kind kind, String label, String emptyMessage) {
            this.kind = kind;
            this.label = label;
            this.emptyMessage = emptyMessage;
        }
    }

    private record Destination(Section section, String id, String label, SearchFilter filter) {
        Destination(Section section, String id, String label) {
            this(section, id, label, SearchFilter.ALL);
        }
    }
    private static final Destination FAVORITES_PAGE = new Destination(Section.FAVORITES, "", Section.FAVORITES.label);
    private record Page(Navidrome.Item parent, List<Navidrome.Item> items,
                        boolean more, long loadedAt, boolean saved, ArtistIndex artistIndex) {
        Page(Navidrome.Item parent, List<Navidrome.Item> items, boolean more, long loadedAt) {
            this(parent, items, more, loadedAt, false, ArtistIndex.EMPTY);
        }
    }
    private record Scroll(int row, int top) {}
    private record TrackAction(String label, Runnable invoke) {}
    private record ScrollKey(Destination destination, boolean grid, FavoriteTab favoriteTab) {}
    private record FavoriteKey(Navidrome.Kind kind, String id) {}
    private enum LoadMode { FIRST_PAGE, NEXT_PAGE }

    private static final class CatalogCache extends LruCache<Destination, Page> {
        CatalogCache() { super(12_000); }
        @Override protected int sizeOf(Destination key, Page value) { return Math.max(1_000, value.items.size()); }
    }

    private record CatalogMemory(CatalogCache pages, LruCache<ScrollKey, Scroll> positions,
                                 AlbumArtwork.Cache covers, ArtworkDiskCache diskCovers, ConnectionStore connection,
                                 String[] draftPassword) {}

    private final Handler main = new Handler(Looper.getMainLooper());
    private final ThreadPoolExecutor catalog = new ThreadPoolExecutor(
            2, 2, 30, TimeUnit.SECONDS, new LinkedBlockingQueue<>());
    private final ExecutorService changes = Executors.newSingleThreadExecutor();
    private final ThreadPoolExecutor playlistPreparation = new ThreadPoolExecutor(
            0, 1, 15, TimeUnit.SECONDS, new LinkedBlockingQueue<>());
    private final ThreadPoolExecutor disconnects = new ThreadPoolExecutor(
            2, 2, 15, TimeUnit.SECONDS, new LinkedBlockingQueue<>());
    private CatalogMemory memory;
    private AlbumArtwork artwork;
    private AlbumPreviewStore albumPreview;
    private LibraryPreviewStore libraryPreview;
    private ListeningHistory listeningHistory;
    private QueueStore savedQueue;
    private TextView previewNotice, newPlaylistButton;
    private TextView rankStatus;
    private ImageButton refreshTrackListButton;
    private ImageButton detailFavorite;
    /** The song count and length under a detail page's title, which the track filter rewrites. */
    private TextView detailInfo;
    private CatalogCache pages;
    private LruCache<ScrollKey, Scroll> positions;
    private final ArrayDeque<Destination> history = new ArrayDeque<>();
    private final java.util.HashSet<FavoriteKey> changingFavorites = new java.util.HashSet<>();
    private final java.util.HashSet<String> savingPlaylistSongs = new java.util.HashSet<>();
    private ConnectionStore store;
    private SharedPreferences libraryPreferences;
    private DataUsage dataUsage;
    private ConnectivityManager network;
    private boolean observingNetwork;
    // Ajustes or Android's Data Saver changed: covers follow at once.
    private final SharedPreferences.OnSharedPreferenceChangeListener dataSettings =
            (preferences, key) -> updateArtworkPolicy();
    private final ConnectivityManager.NetworkCallback networkCallback = new ConnectivityManager.NetworkCallback() {
        @Override public void onCapabilitiesChanged(Network network, NetworkCapabilities capabilities) {
            if (started) artwork.setNetworkAllowed(!dataUsage.shouldSave());
        }

        @Override public void onLost(Network network) {
            if (started) artwork.setNetworkAllowed(!dataUsage.shouldSave());
        }
    };
    private Navidrome api;
    private Destination destination;
    private Future<?> loadTask;
    private LoadMode pendingLoad;
    private RequestCancellation loadCancellation;
    private int loadGeneration;
    private boolean started, setup, connecting, expanded, dragging, pageLoadFailed;
    private boolean gridAlbums, nearListEnd, firstContentReported;
    private FavoriteTab favoriteTab = FavoriteTab.SONGS;
    private String trackFilterQuery = "";
    private EditText searchInput;
    private RecentSearches recentSearches;
    private LinearLayout searchFilters, searchBody;
    private final Runnable delayedSearch = this::runSearch;
    private Page page;
    // A refresh of the page on screen keeps it until the new one arrives, and keeps it if the refresh fails.
    private Destination quietRefresh;
    private LinearLayout root, playerPanel;
    // Hidden while the keyboard is open so search results and filtered lists keep the space.
    private View navigationBar;
    private boolean keyboardShown;
    // The big Buscar title: it gives way to results while the keyboard takes half the screen.
    private TextView searchHeading;
    // The top bar names the page once its own big title has scrolled away (only on pages reached with Back).
    private TextView brandLabel, pageHeading;
    private String brandName;
    private LinearLayout playerHeader, trackSummary, transport;
    private boolean compactPlayer, stackedPlayerHeader;
    private AlbumArtwork.CoverView playerCover;
    private TextView playerTitle, playerSubtitle, elapsed, time;
    private ImageButton shuffleToggle, repeatToggle, playToggle, playerPrevious, playerNext;
    private ImageButton sleepTimerToggle;
    private TextView sleepTimerRemaining;
    private long displayedTimerMinutes;
    private LinearLayout seekPanel;
    private SeekBar seek;
    private AbsListView list;
    private Rows rows;
    // Song id of the current media item, so lists can mark the row that is playing.
    private String playingSongId = "";
    private ListenableFuture<MediaController> controllerFuture;
    private MediaController controller;
    private boolean reconnectAttempted;
    private final Runnable reconnectPlayer = this::connectPlayer;
    // Creating the playback service costs the main thread a few hundred ms, so a restored queue waits for the catalog.
    private boolean playerAfterFirstContent;
    private final Runnable connectDeferredPlayer = () -> {
        if (!playerAfterFirstContent) return;
        playerAfterFirstContent = false;
        connectPlayer();
    };
    private AlertDialog queueDialog, queueTrackDialog;
    private boolean savingQueuePlaylist;
    private ImageButton queueSaveButton;
    private LinearLayout queueUndo;
    private final Runnable hideQueueUndo = () -> {
        // Once shown, the bar keeps its room so the queue does not move under a finger.
        if (queueUndo != null) queueUndo.setVisibility(View.INVISIBLE);
    };
    private AlertDialog httpWarning;
    // The server form, so a rotation or a trip to another app does not throw away what was typed.
    private EditText setupUrl, setupUser, setupPassword;
    private Runnable hidePassword;
    private Bundle formDraft;
    // A list whose header has not yet set its padding and restored its position.
    private AbsListView unsettledList;
    private PopupWindow favoriteUndo;
    private final Runnable hideFavoriteUndo = this::dismissFavoriteUndo;
    private final ViewTreeObserver.OnGlobalLayoutListener placeFavoriteUndo = this::placeFavoriteUndo;
    private QueueRows queueRows;
    private AlertDialog trackDialog;
    private boolean trackDialogLyrics;
    private AlertDialog settingsDialog;
    /** A dialog that was open when the activity was recreated (rotation, font size), to show again. */
    private String reopenDialog;
    /** The player dialog that onStop closed; the state is saved after onStop on Android 9 and later. */
    private String dialogAtStop;
    private LyricsRows lyricsRows;
    private final LruCache<String, SongLyrics> recentLyrics = new LruCache<>(3);
    private Future<?> trackLookup;
    private RequestCancellation trackLookupCancellation;
    private Runnable pendingPlayback;
    private final ArrayList<Runnable> queuedEdits = new ArrayList<>();
    private Future<?> queuePreparation;
    private int queueGeneration;
    private final Runnable progress = this::updateProgress;
    private final Runnable sleepTimerLabel = this::updateSleepTimer;
    private final Player.Listener listener = new Player.Listener() {
        @Override public void onTimelineChanged(Timeline timeline, int reason) {
            if (queueRows != null && reason == Player.TIMELINE_CHANGE_REASON_PLAYLIST_CHANGED) {
                queueRows.updateOrder();
            }
        }

        @Override public void onEvents(Player player, Player.Events events) {
            if (events.contains(Player.EVENT_MEDIA_ITEM_TRANSITION) && trackDialog != null) trackDialog.dismiss();
            updatePlayer();
            reopenPlayerDialog();
            if (queueRows == null) return;
            if (player.getMediaItemCount() == 0) {
                queueDialog.dismiss();
                return;
            }
            if (events.contains(Player.EVENT_SHUFFLE_MODE_ENABLED_CHANGED)) {
                queueRows.updateOrder();
            } else if (events.contains(Player.EVENT_MEDIA_ITEM_TRANSITION)) {
                queueRows.updateCurrent();
            }
        }

        @Override public void onPlayerError(PlaybackException error) {
            toast(playbackError(error));
        }
    };

    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        catalog.allowCoreThreadTimeOut(true);
        disconnects.allowCoreThreadTimeOut(true);
        Object retained = getLastNonConfigurationInstance();
        memory = retained instanceof CatalogMemory savedMemory ? savedMemory
                : new CatalogMemory(new CatalogCache(), new LruCache<>(12), new AlbumArtwork.Cache(this),
                        new ArtworkDiskCache(getCacheDir().toPath().resolve("artwork")), new ConnectionStore(this),
                        new String[1]);
        formDraft = state == null ? null : state.getBundle("serverDraft");
        pages = memory.pages;
        positions = memory.positions;
        artwork = new AlbumArtwork(main, memory.covers, memory.diskCovers, disconnects);
        Path localFiles = getNoBackupFilesDir().toPath();
        albumPreview = new AlbumPreviewStore(localFiles);
        libraryPreview = new LibraryPreviewStore(localFiles);
        listeningHistory = new ListeningHistory(localFiles);
        savedQueue = new QueueStore(localFiles);
        store = memory.connection;
        dataUsage = new DataUsage(this);
        network = getSystemService(ConnectivityManager.class);
        libraryPreferences = getSharedPreferences("library", MODE_PRIVATE);
        recentSearches = new RecentSearches(libraryPreferences);
        gridAlbums = libraryPreferences.getBoolean("grid", true);
        connecting = true;
        showStartup();
        changes.execute(() -> {
            Navidrome account = null;
            boolean failed = false;
            try {
                account = store.load();
            } catch (Exception e) {
                failed = true;
            }
            Navidrome saved = account;
            boolean unavailable = failed;
            main.post(() -> {
                if (isDestroyed()) return;
                connecting = false;
                if (saved == null) {
                    showSetup(unavailable ? "Vuelve a introducir los datos del servidor." : "");
                } else {
                    api = saved;
                    if (!restoreNavigation(state)) {
                        pages.evictAll();
                        positions.evictAll();
                        artwork.clear();
                        select(Section.ALBUMS);
                    }
                    restorePlayerIfNeeded();
                }
            });
        });
        watchBack();
    }

    @Override protected void onSaveInstanceState(Bundle state) {
        super.onSaveInstanceState(state);
        if (setup && setupUrl != null && setupUrl.isAttachedToWindow()) {
            Bundle draft = new Bundle();
            draft.putString("url", setupUrl.getText().toString());
            draft.putString("user", setupUser.getText().toString());
            state.putBundle("serverDraft", draft);
            // The password never goes into the saved state; it only survives in memory, across a rotation.
            memory.draftPassword()[0] = setupPassword.getText().toString();
        }
        if (api == null || destination == null) return;
        rememberScroll();
        state.putString("account", api.identity);
        state.putBundle("destination", navigationEntry(destination));
        ArrayList<Bundle> back = new ArrayList<>();
        for (Destination entry : history) back.add(navigationEntry(entry));
        state.putParcelableArrayList("back", back);
        state.putBoolean("playerExpanded", expanded);
        state.putBoolean("serverForm", setup);
        state.putString("trackFilter", trackFilterQuery);
        state.putString("favoriteTab", favoriteTab.name());
        String openDialog = dialogAtStop != null ? dialogAtStop : openPlayerDialog();
        if (openDialog == null && settingsDialog != null && settingsDialog.isShowing()) openDialog = "settings";
        if (openDialog != null) state.putString("openDialog", openDialog);
        if (destination.section == Section.SEARCH && searchInput != null) {
            state.putInt("queryStart", searchInput.getSelectionStart());
            state.putInt("queryEnd", searchInput.getSelectionEnd());
        }
    }

    /** The player's own dialogs need the controller, which may connect before or after the page is restored. */
    private void reopenPlayerDialog() {
        // After a restart the service reads the queue back from disk, so wait until it has its tracks.
        if (reopenDialog == null || controller == null || controller.getCurrentMediaItem() == null) return;
        String reopen = reopenDialog;
        reopenDialog = null;
        if ("queue".equals(reopen)) showQueue();
        else showTrackDialog("lyrics".equals(reopen));
    }

    private String openPlayerDialog() {
        return queueDialog != null ? "queue" : trackDialog != null ? (trackDialogLyrics ? "lyrics" : "track") : null;
    }

    @Override public Object onRetainNonConfigurationInstance() {
        return memory;
    }

    private Bundle navigationEntry(Destination value) {
        Bundle entry = new Bundle();
        entry.putString("section", value.section.name());
        entry.putString("id", value.id);
        entry.putString("label", value.label);
        entry.putString("filter", value.filter.name());
        Scroll scroll = positions.get(scrollKey(value));
        if (scroll != null) {
            entry.putInt("row", scroll.row);
            entry.putInt("top", scroll.top);
        }
        return entry;
    }

    private boolean restoreNavigation(Bundle state) {
        if (state == null || !api.identity.equals(state.getString("account"))) return false;
        String savedTab = state.getString("favoriteTab", FavoriteTab.SONGS.name());
        for (FavoriteTab tab : FavoriteTab.values()) {
            if (tab.name().equals(savedTab)) favoriteTab = tab;
        }
        Destination target = readNavigationEntry(state.getBundle("destination"));
        if (target == null) return false;
        ArrayList<Bundle> back = state.getParcelableArrayList("back");
        if (back != null) {
            for (Bundle entry : back) {
                Destination visited = readNavigationEntry(entry);
                if (visited != null) history.addLast(visited);
            }
        }
        expanded = state.getBoolean("playerExpanded");
        trackFilterQuery = state.getString("trackFilter", "");
        if (state.getBoolean("serverForm")) {
            destination = target;
            showSetup("");
        } else {
            navigate(target, true);
            reopenDialog = state.getString("openDialog");
            if ("settings".equals(reopenDialog)) {
                reopenDialog = null;
                showSettings();
            }
            reopenPlayerDialog();
            if (searchInput != null && target.section == Section.SEARCH) {
                int start = state.getInt("queryStart", searchInput.length());
                int end = state.getInt("queryEnd", start);
                if (start >= 0 && end >= 0 && start <= searchInput.length() && end <= searchInput.length()) {
                    searchInput.setSelection(start, end);
                }
            }
        }
        return true;
    }

    private Destination readNavigationEntry(Bundle entry) {
        if (entry == null) return null;
        try {
            Section section = Section.valueOf(entry.getString("section", ""));
            SearchFilter filter = SearchFilter.valueOf(entry.getString("filter", SearchFilter.ALL.name()));
            String id = entry.getString("id", "");
            Destination restored = section == Section.ALBUMS ? albumDestination(Navidrome.AlbumOrder.read(id))
                    : new Destination(section, id, entry.getString("label", section.label), filter);
            if (entry.containsKey("row")) {
                positions.put(scrollKey(restored), new Scroll(entry.getInt("row"), entry.getInt("top")));
            }
            return restored;
        } catch (IllegalArgumentException ignored) {
            return null;
        }
    }

    @Override protected void onStart() {
        super.onStart();
        dialogAtStop = null;
        started = true;
        reconnectAttempted = false;
        dataUsage.observeChanges(dataSettings);
        updateArtworkPolicy();
        artwork.setVisible(true);
        restorePlayerIfNeeded();
        if (pendingLoad != null) {
            LoadMode mode = pendingLoad;
            if (mode == LoadMode.FIRST_PAGE && rows == null && !showingRefreshableTrackList()) showLoading();
            load(mode);
            if (mode == LoadMode.NEXT_PAGE) updateMore();
            else if (destination.section != Section.RANK && page != null && page.saved && rows != null) updatePreviewNotice();
        } else if (!setup && showingRefreshableTrackList() && trackListExpired(page)) {
            refreshTrackList();
        }
    }

    @Override protected void onPause() {
        super.onPause();
        if (hidePassword != null) hidePassword.run();
    }

    @Override protected void onStop() {
        started = false;
        dataUsage.stopObservingChanges(dataSettings);
        artwork.setVisible(false);
        updateArtworkPolicy();
        dismissFavoriteUndo();
        dialogAtStop = openPlayerDialog();
        if (queueDialog != null) queueDialog.dismiss();
        if (trackDialog != null) trackDialog.dismiss();
        cancelTrackLookup();
        main.removeCallbacks(progress);
        main.removeCallbacks(sleepTimerLabel);
        if (pendingLoad != null) {
            LoadMode mode = pendingLoad;
            cancelLoad();
            pendingLoad = mode;
        }
        cancelQueuePreparation();
        pendingPlayback = null;
        main.removeCallbacks(reconnectPlayer);
        if (controller != null) controller.removeListener(listener);
        ListenableFuture<MediaController> previous = controllerFuture;
        controller = null;
        controllerFuture = null;
        if (previous != null) MediaController.releaseFuture(previous);
        super.onStop();
    }

    private void updateArtworkPolicy() {
        boolean observe = started && dataUsage.active() && network != null;
        if (observe && !observingNetwork) {
            network.registerDefaultNetworkCallback(networkCallback, main);
            observingNetwork = true;
        } else if (!observe && observingNetwork) {
            network.unregisterNetworkCallback(networkCallback);
            observingNetwork = false;
        }
        artwork.setNetworkAllowed(!dataUsage.shouldSave());
    }

    @Override protected void onDestroy() {
        cancelLoad();
        cancelTrackLookup();
        catalog.shutdownNow();
        cancelQueuePreparation();
        playlistPreparation.shutdownNow();
        artwork.close(isChangingConfigurations());
        disconnects.shutdown();
        changes.shutdown();
        main.removeCallbacksAndMessages(null);
        super.onDestroy();
    }

    @Override public void onTrimMemory(int level) {
        super.onTrimMemory(level);
        if (level >= TRIM_MEMORY_RUNNING_LOW) {
            boolean aggressive = level == TRIM_MEMORY_RUNNING_CRITICAL || level >= TRIM_MEMORY_BACKGROUND;
            artwork.trim(aggressive);
            pages.trimToSize(aggressive ? 0 : 4_000);
        }
    }

    @Override public void onBackPressed() {
        if (!goBack()) super.onBackPressed();
    }

    /** Whether Back stays inside the app; otherwise the system may preview going home. */
    private boolean handlesBack() {
        return connecting || setup && api != null || expanded || !history.isEmpty()
                || destination != null && destination.section != Section.ALBUMS;
    }

    private boolean goBack() {
        if (!handlesBack()) return false;
        if (connecting) return true;
        if (setup && api != null) {
            navigate(destination, true);
        } else if (expanded) {
            expanded = false;
            updatePlayer();
        } else if (!history.isEmpty()) {
            navigate(history.pop(), true);
        } else if (destination != null && destination.section != Section.ALBUMS) {
            // Albums is the start tab: Back from another tab returns there before leaving the app.
            select(Section.ALBUMS);
        }
        return true;
    }

    /** On Android 13 and later Back goes through a callback, registered only while the app has a step to go back to. */
    private void watchBack() {
        if (Build.VERSION.SDK_INT < 33) return;
        android.window.OnBackInvokedCallback callback = () -> {
            if (!goBack()) super.onBackPressed();
        };
        boolean[] registered = {false};
        getWindow().getDecorView().getViewTreeObserver().addOnPreDrawListener(() -> {
            // Every change of page, player or form redraws the window, so checking here keeps the callback current.
            boolean wanted = handlesBack();
            if (wanted != registered[0]) {
                registered[0] = wanted;
                if (wanted) {
                    getOnBackInvokedDispatcher().registerOnBackInvokedCallback(
                            android.window.OnBackInvokedDispatcher.PRIORITY_DEFAULT, callback);
                } else {
                    getOnBackInvokedDispatcher().unregisterOnBackInvokedCallback(callback);
                }
            }
            return true;
        });
    }

    private void restorePlayerIfNeeded() {
        Navidrome account = api;
        if (!started || account == null || controllerFuture != null) return;
        if (PlaybackService.hasLiveQueue(account.identity)) {
            connectPlayer();
            return;
        }
        PlaybackService.checkSavedQueue(savedQueue, account.identity, saved -> main.post(() -> {
            if (started && api == account && (saved || PlaybackService.hasLiveQueue(account.identity))) {
                if (firstContentReported) {
                    connectPlayer();
                } else {
                    playerAfterFirstContent = true;
                    // In case no catalog page gets drawn (an error, the setup screen), do not wait forever.
                    main.postDelayed(connectDeferredPlayer, 3_000);
                }
            }
        }));
    }

    private void connectPlayer() {
        if (!started || api == null || controllerFuture != null) return;
        main.removeCallbacks(reconnectPlayer);
        SessionToken token = new SessionToken(this, new ComponentName(this, PlaybackService.class));
        ListenableFuture<MediaController> future = new MediaController.Builder(this, token)
                .setListener(new MediaController.Listener() {
                    @Override public void onExtrasChanged(MediaController source, Bundle extras) {
                        if (controller == source) updateSleepTimer();
                    }

                    @Override public void onDisconnected(MediaController disconnected) {
                        if (controller != disconnected) return;
                        disconnected.removeListener(listener);
                        controller = null;
                        controllerFuture = null;
                        if (queueDialog != null) queueDialog.dismiss();
                        if (trackDialog != null) trackDialog.dismiss();
                        updatePlayer();
                        retryController();
                    }
                })
                .buildAsync();
        controllerFuture = future;
        future.addListener(() -> {
            if (controllerFuture != future) return;
            MediaController attached = null;
            try {
                attached = future.get();
            } catch (Exception ignored) {
                // Starting or binding the media service can fail.
            }
            if (attached == null || !attached.isConnected()) {
                controllerFuture = null;
                retryController();
                return;
            }
            controller = attached;
            controller.addListener(listener);
            Runnable action = pendingPlayback;
            pendingPlayback = null;
            if (action != null) action.run();
            updatePlayer();
            reopenPlayerDialog();
        }, command -> main.post(command));
    }

    private void retryController() {
        if (!started) return;
        if (!reconnectAttempted) {
            reconnectAttempted = true;
            main.postDelayed(reconnectPlayer, 250);
        } else if (pendingPlayback != null) {
            pendingPlayback = null;
            toast("El reproductor no está disponible.");
        }
    }

    private void select(Section section) {
        boolean reselected = history.isEmpty() && destination != null && destination.section == section;
        history.clear();
        Destination target = section == Section.ALBUMS
                ? albumDestination(Navidrome.AlbumOrder.read(libraryPreferences.getString("album_order", null)))
                : new Destination(section, "", section.label);
        if (reselected) {
            // Tapping the tab you are on goes back to the top of its list, as across Android.
            positions.remove(scrollKey(target));
            unsettledList = list;
        }
        navigate(target, false);
    }

    private static Destination albumDestination(Navidrome.AlbumOrder order) {
        return new Destination(Section.ALBUMS, order.name(), Section.ALBUMS.label);
    }

    private void open(Navidrome.Item item) {
        if (item.kind == Navidrome.Kind.GENRE) {
            chooseGenre(item.name);
            return;
        }
        Section section = switch (item.kind) {
            case ARTIST -> Section.ARTIST;
            case PLAYLIST -> Section.PLAYLIST;
            case ALBUM -> Section.ALBUM;
            case SONG, GENRE -> throw new IllegalArgumentException("El elemento no tiene una ficha.");
        };
        openDetail(section, item.id, item.name);
    }

    private void openDetail(Section section, String id, String label) {
        history.push(destination);
        Destination target = new Destination(section, id, label);
        if (section == Section.PLAYLIST) pages.remove(target);
        // Opening a page afresh starts at its top; only Back returns to where it was left.
        positions.remove(scrollKey(target));
        navigate(target, section != Section.SIMILAR);
    }

    private void openDiscovery() {
        pages.remove(new Destination(Section.DISCOVERY, "", Section.DISCOVERY.label));
        openDetail(Section.DISCOVERY, "", Section.DISCOVERY.label);
    }

    private void chooseGenre(String genre) {
        if (!history.isEmpty() && history.peek().section == Section.DISCOVERY) history.pop();
        Destination target = new Destination(Section.DISCOVERY, genre, Section.DISCOVERY.label);
        pages.remove(target);
        navigate(target, false);
    }

    private void navigate(Destination target, boolean allowCache) {
        // An offer to restore a favorite only makes sense next to the list it vanished from.
        if (target.section != Section.FAVORITES) dismissFavoriteUndo();
        quietRefresh = null;
        rememberScroll();
        // A new page needs the room: an expanded player would leave it only a few rows.
        if (expanded && destination != null && !target.equals(destination)) {
            expanded = false;
            updatePlayer();
        }
        if (destination != null && !target.equals(destination)) trackFilterQuery = "";
        cancelLoad();
        pageLoadFailed = false;
        searchBody = null;
        setup = false;
        destination = target;
        Page cached = pages.get(target);
        if (cached != null && refreshableTrackList(target.section)) {
            showPage(cached);
            if (trackListExpired(cached)) refreshTrackList();
        } else if (cached != null && (allowCache || SystemClock.elapsedRealtime() - cached.loadedAt < CACHE_MS)) {
            showPage(cached);
        } else if (cached != null && target.section == Section.ALBUMS) {
            // Keep the pages already loaded and the position; check the first page quietly.
            showPage(cached);
            load(LoadMode.FIRST_PAGE);
        } else if (target.section == Section.SEARCH && target.id.isEmpty()) {
            showPage(new Page(null, Collections.emptyList(), false, SystemClock.elapsedRealtime()));
        } else {
            page = null;
            showLoading();
            load(LoadMode.FIRST_PAGE);
        }
    }

    private static boolean refreshableTrackList(Section section) {
        return section == Section.RANK || section == Section.FAVORITES;
    }

    private boolean showingRefreshableTrackList() {
        return page != null && refreshTrackListButton != null;
    }

    private boolean trackListExpired(Page loaded) {
        if (destination.section == Section.RANK) return rankExpired(loaded.loadedAt);
        return SystemClock.elapsedRealtime() - loaded.loadedAt >= CACHE_MS;
    }

    /** While saving data on a metered network, a ranking already at hand is only refreshed by hand. */
    private boolean rankExpired(long loadedAt) {
        return SystemClock.elapsedRealtime() - loadedAt >= RANK_CACHE_MS && !dataUsage.shouldSave();
    }

    private void refreshTrackList() {
        if (pendingLoad != null) return;
        if (page == null) showLoading();
        load(LoadMode.FIRST_PAGE);
    }

    private void updateTrackListRefresh() {
        boolean refreshing = pendingLoad != null;
        if (refreshTrackListButton != null) refreshTrackListButton.setEnabled(!refreshing);
        if (rankStatus != null) {
            if (page != null && page.saved) {
                rankStatus.setText(refreshing ? "Clasificación guardada · Actualizando…" : "Clasificación guardada");
            } else {
                rankStatus.setText(refreshing ? "Actualizando clasificación…" : "Tus 50 canciones con más reproducciones");
            }
        }
    }

    private void rememberScroll() {
        // Until the header has padded the list and scrolled it into place, its rows sit at stale offsets.
        if (list != null && list == unsettledList) return;
        if (list != null && trackFilterQuery.isEmpty() && list.getChildCount() != 0) {
            positions.put(scrollKey(), new Scroll(list.getFirstVisiblePosition(),
                    list.getChildAt(0).getTop() - list.getPaddingTop()));
        }
    }

    private boolean showsAlbumGrid() {
        return isAlbumCollection(destination.section) && gridAlbums;
    }

    private static boolean isAlbumCollection(Section section) {
        return section == Section.ALBUMS || section == Section.ARTIST;
    }

    private ScrollKey scrollKey() {
        return scrollKey(destination);
    }

    private ScrollKey scrollKey(Destination target) {
        return new ScrollKey(target, isAlbumCollection(target.section) && gridAlbums,
                target.section == Section.FAVORITES ? favoriteTab : null);
    }

    private void changeAlbumLayout() {
        rememberScroll();
        Scroll previous = positions.get(scrollKey());
        gridAlbums = !gridAlbums;
        libraryPreferences.edit().putBoolean("grid", gridAlbums).apply();
        if (previous != null) positions.put(scrollKey(), new Scroll(previous.row, 0));
        showPage(page);
    }

    private void cancelLoad() {
        main.removeCallbacks(delayedSearch);
        pendingLoad = null;
        ++loadGeneration;
        if (loadCancellation != null) {
            loadCancellation.cancel();
            loadCancellation = null;
        }
        if (loadTask != null) {
            loadTask.cancel(true);
            if (loadTask instanceof Runnable pending) catalog.remove(pending);
            loadTask = null;
        }
    }

    private void load(LoadMode mode) {
        cancelLoad();
        pendingLoad = mode;
        if (refreshableTrackList(destination.section)) updateTrackListRefresh();
        if (!started) return;
        boolean append = mode == LoadMode.NEXT_PAGE;
        int generation = loadGeneration;
        Destination target = destination;
        loadCancellation = new RequestCancellation(disconnects);
        Navidrome account = api.cancellable(loadCancellation);
        int offset = append ? ((CatalogItems) page.items).nextOffset() : 0;
        Navidrome.AlbumOrder previewOrder = !append && target.section == Section.ALBUMS
                ? Navidrome.AlbumOrder.read(target.id) : null;
        boolean readFavoritePreview = target.section == Section.FAVORITES && page == null;
        boolean readRankPreview = target.section == Section.RANK && page == null;
        loadTask = catalog.submit(() -> {
            try {
                AlbumPreviewStore.Snapshot preview = previewOrder == null ? null
                        : displayAlbumPreview(account.identity, previewOrder, generation);
                if (readFavoritePreview) displayFavoritePreview(account.identity, generation);
                if (readRankPreview) {
                    Page savedRank = readSavedRanking(account.identity);
                    if (savedRank != null) {
                        if (!rankExpired(savedRank.loadedAt)) {
                            main.post(() -> completeCatalogLoad(target, generation, false, account.identity, savedRank));
                            return;
                        }
                        main.post(() -> {
                            if (loadGeneration == generation && !isDestroyed() && page == null) {
                                pages.put(target, savedRank);
                                showPage(savedRank);
                            }
                        });
                    }
                }
                Page result = fetch(account, target, offset);
                main.post(() -> completeCatalogLoad(target, generation, append, account.identity, result));
                if (previewOrder != null && !Thread.currentThread().isInterrupted()) {
                    try {
                        albumPreview.save(account.identity, previewOrder, System.currentTimeMillis(), result.items, preview);
                    } catch (IOException ignored) {
                        // The current catalogue is already available in memory.
                    }
                }
            } catch (Exception e) {
                if (Thread.currentThread().isInterrupted()) return;
                String message = connectionError(e);
                main.post(() -> {
                    if (loadGeneration != generation || isDestroyed()) return;
                    loadTask = null;
                    loadCancellation = null;
                    pendingLoad = null;
                    boolean quiet = !append && target.equals(quietRefresh);
                    if (quiet) {
                        quietRefresh = null;
                        if (list != null) list.setAlpha(1f);
                    }
                    if (append) {
                        pageLoadFailed = true;
                        updateMore();
                        toast(message);
                    } else if (page != null && page.saved && target.section != Section.RANK) {
                        updatePreviewNotice();
                        toast(message);
                    } else if (showingRefreshableTrackList()) {
                        updateTrackListRefresh();
                        toast(message);
                    } else if (!quiet && refreshingAlbums(target, false)) {
                        // The albums already on screen stay usable; the next visit checks again.
                    } else if (quiet && page != null) {
                        toast(message);
                    } else {
                        prepareResults();
                        message(message, false, () -> {
                            showLoading();
                            load(LoadMode.FIRST_PAGE);
                        });
                    }
                });
            }
        });
    }

    private void completeCatalogLoad(Destination target, int generation, boolean append, String account, Page result) {
        if (loadGeneration != generation || isDestroyed()) return;
        loadTask = null;
        loadCancellation = null;
        pendingLoad = null;
        if (!append && target.equals(quietRefresh)) {
            quietRefresh = null;
            if (list != null) list.setAlpha(1f);
        }
        if (!result.saved && refreshableTrackList(target.section)) {
            long savedAt = System.currentTimeMillis();
            changes.execute(() -> {
                try {
                    if (target.section == Section.FAVORITES) libraryPreview.saveFavorites(account, result.items);
                    else libraryPreview.saveRanking(account, savedAt, result.items);
                } catch (IOException ignored) {
                    // The server results remain available in memory.
                }
            });
        }
        if (refreshingAlbums(target, append) && startsWith(page.items, result.items)) {
            // Nothing changed at the top of the catalogue: keep every loaded page and the scroll position.
            Page kept = new Page(page.parent, page.items, page.more, result.loadedAt);
            pages.put(target, kept);
            page = kept;
            return;
        }
        Page loaded = applyCatalogPage(target, result, append);
        if (target.section != Section.HISTORY && target.section != Section.PLAYLIST_PICKER) {
            pages.put(target, loaded);
        }
        if (append) {
            page = loaded;
            rows.notifyDataSetChanged();
            updateMore();
        } else {
            if (page != null && (page.saved || refreshableTrackList(target.section))) rememberScroll();
            showPage(loaded);
        }
    }

    private boolean refreshingAlbums(Destination target, boolean append) {
        return !append && target.section == Section.ALBUMS && target.equals(destination) && page != null && !page.saved;
    }

    private static boolean startsWith(List<Navidrome.Item> items, List<Navidrome.Item> prefix) {
        if (prefix.size() > items.size()) return false;
        for (int i = 0; i < prefix.size(); i++) {
            if (!items.get(i).id.equals(prefix.get(i).id)) return false;
        }
        return true;
    }

    private Page readSavedRanking(String account) {
        try {
            long now = System.currentTimeMillis();
            LibraryPreviewStore.Ranking ranking = libraryPreview.loadRanking(account, now);
            if (ranking == null) return null;
            long loadedAt = SystemClock.elapsedRealtime() - (now - ranking.savedAt());
            return new Page(null, ranking.items(), false, loadedAt, true, ArtistIndex.EMPTY);
        } catch (IOException ignored) {
            return null;
        }
    }

    private AlbumPreviewStore.Snapshot displayAlbumPreview(String account, Navidrome.AlbumOrder order, int generation) {
        try {
            AlbumPreviewStore.Snapshot preview = albumPreview.load(account, order, System.currentTimeMillis());
            if (preview != null && !preview.albums().isEmpty()) {
                main.post(() -> {
                    if (loadGeneration == generation && !isDestroyed() && page == null) {
                        showPage(new Page(null, preview.albums(), false, 0, true, ArtistIndex.EMPTY));
                    }
                });
            }
            return preview;
        } catch (IOException ignored) {
            return null;
        }
    }

    private void updatePreviewNotice() {
        boolean loading = loadTask != null;
        String title = destination.section == Section.FAVORITES ? "Favoritas guardadas" : "Catálogo guardado";
        previewNotice.setText(title + (loading ? " · Actualizando…" : " · Reintentar"));
        previewNotice.setEnabled(!loading);
    }

    private void displayFavoritePreview(String account, int generation) {
        try {
            List<Navidrome.Item> items = libraryPreview.loadFavorites(account);
            if (items == null) return;
            main.post(() -> {
                if (loadGeneration == generation && !isDestroyed() && page == null) {
                    showPage(new Page(null, items, false, 0, true, ArtistIndex.EMPTY));
                }
            });
        } catch (IOException ignored) {
            // A damaged preview does not prevent loading favorites from Navidrome.
        }
    }

    private Page applyCatalogPage(Destination target, Page result, boolean append) {
        boolean paginated = target.section == Section.ALBUMS
                || target.section == Section.SEARCH && target.filter.kind != null;
        if (!paginated) return result;
        CatalogItems items = append ? (CatalogItems) page.items : new CatalogItems();
        // Remove the old size from the cache before growing the same list in place.
        if (append) pages.remove(target);
        items.append(result.items);
        return new Page(result.parent, items, result.more, result.loadedAt);
    }

    private Page fetch(Navidrome account, Destination target, int offset) throws IOException {
        Navidrome.Result detail = null;
        List<Navidrome.Item> data;
        boolean more = false;
        ArtistIndex index = ArtistIndex.EMPTY;
        switch (target.section) {
            case ALBUMS -> {
                data = account.albums(Navidrome.AlbumOrder.read(target.id), offset);
                more = data.size() == Navidrome.ALBUM_PAGE;
            }
            case ARTISTS -> {
                Navidrome.Result artists = account.artists();
                data = artists.items;
                index = new ArtistIndex(artists.artistGroups);
            }
            case FAVORITES -> data = account.favorites();
            case DISCOVERY -> data = account.randomSongs(target.id);
            case SIMILAR -> data = account.similarSongs(target.id);
            case GENRES -> data = account.genres();
            case PLAYLISTS -> data = account.playlists();
            case PLAYLIST_PICKER -> data = account.editablePlaylists();
            case RANK -> data = account.mostPlayed();
            case HISTORY -> {
                data = new ArrayList<>();
                for (QueueStore.Track track : listeningHistory.load(account.identity)) data.add(new Navidrome.Item(track));
            }
            case SEARCH -> {
                boolean filtered = target.filter.kind != null;
                data = account.search(target.id, target.filter.kind, offset, filtered ? SEARCH_PAGE : 12);
                more = filtered && data.size() == SEARCH_PAGE;
            }
            case ARTIST -> { detail = account.artist(target.id); data = detail.items; }
            case ALBUM -> { detail = account.album(target.id); data = detail.items; }
            case PLAYLIST -> { detail = account.playlist(target.id); data = detail.items; }
            default -> throw new AssertionError(target.section);
        }
        return new Page(detail == null ? null : detail.parent, data, more,
                SystemClock.elapsedRealtime(), false, index);
    }

    private void prepareResults() {
        if (destination.section == Section.SEARCH && searchBody != null) {
            searchBody.removeAllViews();
            list = null;
            rows = null;
        } else {
            screen();
        }
    }

    private void showLoading() {
        prepareResults();
        message(destination.section == Section.RANK
                ? "Consultando el historial de reproducción…" : "Cargando…", true, null);
    }

    private void showPage(Page data) {
        page = data;
        prepareResults();
        if (data.saved && destination.section != Section.RANK) {
            previewNotice = button("", false, () -> {
                if (loadTask != null) return;
                load(LoadMode.FIRST_PAGE);
                updatePreviewNotice();
            });
            LinearLayout.LayoutParams placement = new LinearLayout.LayoutParams(-1, dp(48));
            placement.topMargin = dp(6);
            rootBody.addView(previewNotice, placement);
            updatePreviewNotice();
        }
        if (destination.section == Section.RANK) {
            rankStatus = label("", 14, MUTED);
            rankStatus.setPadding(0, dp(8), 0, 0);
            rootBody.addView(rankStatus);
        }
        if (refreshableTrackList(destination.section)) updateTrackListRefresh();
        if (destination.section == Section.SIMILAR && !destination.label.isEmpty()) {
            rootBody.addView(label(destination.label, 16, MUTED));
        }
        int detailAt = data.parent == null ? -1 : rootBody.getChildCount();
        if (data.parent != null) addDetail(data.parent, data.items);
        if (destination.section == Section.ARTIST && !data.items.isEmpty()) {
            LinearLayout albums = line();
            TextView heading = label("Álbumes", 18, TEXT);
            heading.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
            if (Build.VERSION.SDK_INT >= 28) heading.setAccessibilityHeading(true);
            albums.addView(heading, new LinearLayout.LayoutParams(0, -2, 1));
            albums.addView(albumLayoutButton(), new LinearLayout.LayoutParams(dp(48), dp(48)));
            LinearLayout.LayoutParams separated = new LinearLayout.LayoutParams(-1, -2);
            separated.topMargin = dp(10);
            rootBody.addView(albums, separated);
        }
        boolean favorites = destination.section == Section.FAVORITES;
        List<Navidrome.Item> listed = data.items;
        if (favorites) {
            addFavoriteTabs();
            listed = itemsOfKind(data.items, favoriteTab.kind);
        }
        List<Navidrome.Item> playable = switch (destination.section) {
            case FAVORITES -> favoriteTab == FavoriteTab.SONGS ? listed : Collections.emptyList();
            case ALBUM, RANK, HISTORY, SEARCH, PLAYLIST, DISCOVERY, SIMILAR -> songs(data.items);
            default -> Collections.emptyList();
        };
        boolean filterable = !playable.isEmpty() && (destination.section == Section.PLAYLIST
                || destination.section == Section.FAVORITES);
        boolean albumTracks = destination.section == Section.ALBUM;
        List<Navidrome.Item> visibleItems = filterable || albumTracks ? playable : listed;
        TextView playButton = null;
        View shuffleButton = null;
        if (!playable.isEmpty() && (destination.section == Section.ALBUM
                || destination.section == Section.FAVORITES || destination.section == Section.RANK
                || destination.section == Section.PLAYLIST || destination.section == Section.HISTORY
                || destination.section == Section.SIMILAR)) {
            LinearLayout actions = line();
            actions.setPadding(0, dp(12), 0, dp(8));
            playButton = iconTextButton(R.drawable.ic_play, "Reproducir", true,
                    () -> play(filterable ? rows.items : playable, 0, false));
            actions.addView(playButton, new LinearLayout.LayoutParams(-2, dp(48)));
            LinearLayout.LayoutParams second = new LinearLayout.LayoutParams(dp(48), dp(48));
            second.leftMargin = dp(10);
            shuffleButton = roundIconButton(R.drawable.ic_shuffle, "Aleatorio",
                    () -> play(filterable ? rows.items : playable, 0, true));
            actions.addView(shuffleButton, second);
            // The short side pane of a landscape screen would push the actions below its edge, so lead with them.
            if (listArea != rootBody && detailAt >= 0) rootBody.addView(actions, detailAt);
            else rootBody.addView(actions);
        }
        if (destination.section == Section.DISCOVERY && !playable.isEmpty()) {
            LinearLayout actions = line();
            actions.setPadding(0, dp(12), 0, dp(8));
            actions.addView(iconTextButton(R.drawable.ic_play, "Reproducir", true, () -> play(playable, 0, false)),
                    new LinearLayout.LayoutParams(-2, dp(48)));
            LinearLayout.LayoutParams second = new LinearLayout.LayoutParams(dp(48), dp(48));
            second.leftMargin = dp(10);
            actions.addView(roundIconButton(R.drawable.ic_shuffle, "Aleatorio", () -> play(playable, 0, true)), second);
            rootBody.addView(actions);
        }
        if (visibleItems.isEmpty() && !data.more) {
            if (destination.section == Section.SEARCH && destination.id.isEmpty() && showRecentSearches()) {
                reportFirstContent();
                return;
            }
            String empty = switch (destination.section) {
                case SEARCH -> destination.id.isEmpty() ? "Busca un artista, un álbum o una canción."
                        : "No hay resultados para esta búsqueda.";
                case ALBUMS -> switch (Navidrome.AlbumOrder.read(destination.id)) {
                    case RECENT, FREQUENT -> "Todavía no hay álbumes en tu historial de Navidrome.";
                    default -> "Aquí todavía no hay álbumes.";
                };
                case FAVORITES -> favoriteTab.emptyMessage;
                case ALBUM -> "Este álbum no contiene canciones.";
                case RANK -> "El servidor todavía no registra reproducciones de canciones.";
                case HISTORY -> "Cuando escuches una canción, aparecerá aquí.";
                case DISCOVERY -> destination.id.isEmpty() ? "No hay canciones disponibles."
                        : "No hay canciones disponibles de este género.";
                case SIMILAR -> "Navidrome no encontró canciones relacionadas con este artista.";
                case GENRES -> "Navidrome todavía no tiene géneros para esta biblioteca.";
                case PLAYLISTS -> "Tu cuenta todavía no tiene listas disponibles en Navidrome.";
                case PLAYLIST_PICKER -> "Tu cuenta todavía no tiene listas editables en Navidrome.";
                case PLAYLIST -> "Esta lista no contiene canciones.";
                default -> "Aquí todavía no hay música.";
            };
            message(empty, false, null);
            reportFirstContent();
            return;
        }

        boolean grid = showsAlbumGrid();
        list = grid ? makeAlbumGrid() : makeCatalogList();
        if (destination.section == Section.PLAYLIST_PICKER) {
            setPlaylistPickerBusy(savingPlaylistSongs.contains(destination.id));
        }
        list.setClipToPadding(false);
        list.setPadding(0, dp(5), 0, dp(4));
        AlbumDiscs discs = albumTracks ? AlbumDiscs.from(playable) : AlbumDiscs.EMPTY;
        rows = new Rows(visibleItems, grid, data.artistIndex, discs);
        list.setAdapter(rows);
        if (data.artistIndex.sections().length > 1) list.setFastScrollEnabled(true);
        Scroll scroll = positions.get(scrollKey());
        if (scroll != null && rows.getCount() > 0) {
            list.setSelectionFromTop(Math.min(scroll.row, rows.getCount() - 1), scroll.top);
        }
        list.setOnItemClickListener((parent, view, position, id) -> {
            if (position >= rows.getCount()) return;
            AlbumDiscs.Disc disc = discs.headerAt(position);
            if (disc != null) {
                showDiscPlayback(disc, playable);
                return;
            }
            int trackIndex = discs.trackIndex(position);
            Navidrome.Item item = rows.items.get(trackIndex);
            if (destination.section == Section.SEARCH) {
                recentSearches.remember(api.identity, destination.id);
                hideSearchKeyboard(searchInput);
            }
            if (destination.section == Section.PLAYLIST_PICKER) {
                addToServerPlaylist(item);
            } else if (item.kind == Navidrome.Kind.SONG) {
                List<Navidrome.Item> queue = filterable ? rows.items
                        : destination.section == Section.SEARCH ? songs(rows.items) : playable;
                int index = filterable || albumTracks ? trackIndex : queue.indexOf(item);
                if (index >= 0) play(queue, index, false);
            } else {
                open(item);
            }
        });
        if (!playable.isEmpty()) {
            list.setOnItemLongClickListener((parent, view, position, id) -> {
                if (position >= rows.getCount()) return false;
                Navidrome.Item item = rows.getItem(position);
                if (item == null || item.kind != Navidrome.Kind.SONG) return false;
                showTrackOptions(item);
                return true;
            });
        }
        if (filterable) addTrackFilter(playable, list, rows, playButton, shuffleButton);
        listArea.addView(list, new LinearLayout.LayoutParams(-1, 0, 1));
        scrollHeaderWithList();
        if (destination.section == Section.ALBUMS || data.more) addPagination();
        reportFirstContent();
    }

    private void showDiscPlayback(AlbumDiscs.Disc disc, List<Navidrome.Item> album) {
        List<Navidrome.Item> tracks = album.subList(disc.start(), disc.end());
        new AlertDialog.Builder(this).setTitle("Disco " + disc.number())
                .setItems(new String[] {"Reproducir disco", "Aleatorio en este disco"},
                        (dialog, option) -> play(tracks, 0, option == 1))
                .setNegativeButton("Cerrar", null)
                .show();
    }

    private void addTrackFilter(List<Navidrome.Item> tracks, AbsListView results, Rows adapter,
                                TextView playButton, View shuffleButton) {
        EditText query = input("Filtrar canciones", InputType.TYPE_CLASS_TEXT, trackFilterQuery);
        query.setFilters(new InputFilter[] {new InputFilter.LengthFilter(160)});
        query.setImeOptions(EditorInfo.IME_ACTION_DONE | EditorInfo.IME_FLAG_NO_EXTRACT_UI);
        query.setOnEditorActionListener((view, action, event) -> {
            if (action != EditorInfo.IME_ACTION_DONE) return false;
            getSystemService(InputMethodManager.class).hideSoftInputFromWindow(query.getWindowToken(), 0);
            query.clearFocus();
            return true;
        });
        ImageButton clear = iconButton(R.drawable.ic_close, "Borrar filtro", () -> query.setText(""));
        rootBody.addView(clearableField(query, clear, 48));
        TextView empty = label("Ninguna canción coincide con el filtro.", 14, MUTED);
        empty.setGravity(Gravity.CENTER);
        empty.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        listArea.addView(empty, new LinearLayout.LayoutParams(-1, 0, 1));
        results.setEmptyView(empty);
        TextView info = detailInfo;
        CharSequence allTracks = info == null ? null : info.getText();
        if (info != null) info.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);

        class FilterInput implements TextWatcher, View.OnAttachStateChangeListener {
            private Future<?> work;
            private Runnable pending;
            private int generation;

            private void cancel() {
                generation++;
                if (pending != null) main.removeCallbacks(pending);
                if (work != null) {
                    work.cancel(true);
                    if (work instanceof Runnable task) catalog.remove(task);
                    work = null;
                }
            }

            private void display(List<Navidrome.Item> matches) {
                if (adapter.items != matches) {
                    adapter.items = matches;
                    adapter.notifyDataSetChanged();
                    Scroll previous = matches == tracks ? positions.get(scrollKey()) : null;
                    if (previous != null && previous.row < matches.size()) {
                        results.setSelectionFromTop(previous.row, previous.top);
                    } else {
                        results.setSelection(0);
                    }
                }
                results.setEnabled(true);
                setPlaybackEnabled(!matches.isEmpty());
                // Play and Shuffle take only the matches, so the header says how many there are.
                if (info != null) {
                    info.setText(matches == tracks ? allTracks
                            : matches.size() + " de " + songCount(tracks.size()));
                }
            }

            private void setPlaybackEnabled(boolean enabled) {
                playButton.setEnabled(enabled);
                shuffleButton.setEnabled(enabled);
            }

            private void update(String text) {
                cancel();
                clear.setVisibility(text.isEmpty() ? View.INVISIBLE : View.VISIBLE);
                if (text.isEmpty()) {
                    display(tracks);
                    return;
                }
                results.setEnabled(false);
                setPlaybackEnabled(false);
                int revision = generation;
                pending = () -> work = catalog.submit(() -> {
                    List<Navidrome.Item> tracksFound = TrackFilter.apply(tracks, text);
                    if (tracksFound == null) return;
                    main.post(() -> {
                        if (revision == generation && rows == adapter) {
                            work = null;
                            display(tracksFound);
                        }
                    });
                });
                main.postDelayed(pending, 150);
            }

            @Override public void beforeTextChanged(CharSequence text, int start, int count, int after) {}
            @Override public void afterTextChanged(Editable text) {}
            @Override public void onTextChanged(CharSequence text, int start, int before, int count) {
                if (rows != adapter) return;
                if (trackFilterQuery.isEmpty()) rememberScroll();
                trackFilterQuery = text.toString().trim();
                update(trackFilterQuery);
            }
            @Override public void onViewAttachedToWindow(View view) { update(trackFilterQuery); }
            @Override public void onViewDetachedFromWindow(View view) { cancel(); }
        }
        FilterInput filter = new FilterInput();
        query.addTextChangedListener(filter);
        query.addOnAttachStateChangeListener(filter);
        if (query.isAttachedToWindow()) filter.onViewAttachedToWindow(query);
    }

    private void reportFirstContent() {
        if (firstContentReported) return;
        View content = root;
        content.getViewTreeObserver().addOnDrawListener(new ViewTreeObserver.OnDrawListener() {
            private boolean posted;

            @Override public void onDraw() {
                if (posted) return;
                posted = true;
                ViewTreeObserver drawn = content.getViewTreeObserver();
                main.post(() -> {
                    if (drawn.isAlive()) drawn.removeOnDrawListener(this);
                    if (content == root && content.isShown() && !firstContentReported && !isDestroyed()) {
                        firstContentReported = true;
                        reportFullyDrawn();
                        if (playerAfterFirstContent) {
                            main.removeCallbacks(connectDeferredPlayer);
                            main.post(connectDeferredPlayer);
                        }
                    }
                });
            }
        });
    }

    // The page header rides on top of the list and scrolls away with it, so a tall header (large fonts,
    // expanded player) never leaves the list with a single visible row.
    private void scrollHeaderWithList() {
        AbsListView results = list;
        int at = rootBody.indexOfChild(results);
        if (listArea != rootBody || at <= 0) return;
        View empty = results.getEmptyView();
        LinearLayout header = column();
        header.setBackgroundColor(BACKGROUND);
        ArrayList<View> moved = new ArrayList<>();
        for (int i = 0; i < at; i++) {
            View child = rootBody.getChildAt(i);
            if (child != empty) moved.add(child);
        }
        for (View child : moved) {
            ViewGroup.LayoutParams params = child.getLayoutParams();
            rootBody.removeView(child);
            header.addView(child, params);
        }
        FrameLayout stack = new FrameLayout(this);
        rootBody.addView(stack, rootBody.indexOfChild(results), new LinearLayout.LayoutParams(-1, 0, 1));
        rootBody.removeView(results);
        stack.addView(results, new FrameLayout.LayoutParams(-1, -1));
        if (empty != null) {
            rootBody.removeView(empty);
            stack.addView(empty, new FrameLayout.LayoutParams(-1, -1));
        }
        stack.addView(header, new FrameLayout.LayoutParams(-1, -2, Gravity.TOP));
        Runnable place = () -> {
            int height = header.getHeight();
            boolean listed = results.getVisibility() == View.VISIBLE && results.getChildCount() != 0;
            int hidden = !listed ? 0 : results.getFirstVisiblePosition() > 0 ? height
                    : results.getPaddingTop() - results.getChildAt(0).getTop();
            float shift = -Math.max(0, Math.min(hidden, height));
            if (header.getTranslationY() != shift) header.setTranslationY(shift);
            updateBrand();
        };
        // The list cannot honour a saved position until it knows the header height, so restore it here.
        Scroll saved = positions.get(scrollKey());
        boolean[] restored = {false};
        // True once the list has the header's padding and has been scrolled into place.
        boolean[] settled = {false};
        unsettledList = results;
        header.addOnLayoutChangeListener((view, left, top, right, bottom, oldLeft, oldTop, oldRight, oldBottom) -> {
            int padding = view.getHeight() + dp(5);
            if (results.getPaddingTop() == padding) {
                settled[0] = true;
                if (unsettledList == results) unsettledList = null;
                return;
            }
            settled[0] = false;
            unsettledList = results;
            view.post(() -> {
                if (list != results || results.getPaddingTop() == padding) return;
                int row = results.getFirstVisiblePosition();
                int offset = results.getChildCount() == 0 ? 0 : results.getChildAt(0).getTop() - results.getPaddingTop();
                if (!restored[0]) {
                    // The first layout ignored the old padding (and a grid ignores the saved row), so use the saved position.
                    restored[0] = true;
                    if (saved != null && trackFilterQuery.isEmpty() && saved.row() < results.getCount()) {
                        row = saved.row();
                        offset = saved.top();
                    } else if (row == 0) {
                        offset = 0;
                    }
                }
                int wanted = row;
                int target = offset;
                results.setPadding(0, padding, 0, dp(4));
                if (empty != null) empty.setPadding(0, view.getHeight(), 0, 0);
                // Selections are unreliable in a grid in touch mode, so scroll the content into place instead.
                results.addOnLayoutChangeListener(new View.OnLayoutChangeListener() {
                    @Override public void onLayoutChange(View changed, int l, int t, int r, int b, int ol, int ot, int or, int ob) {
                        results.removeOnLayoutChangeListener(this);
                        results.post(() -> {
                            if (list != results) return;
                            // scrollListBy fills the rows it uncovers at once, so walk to the saved row directly.
                            int[] lastShift = {Integer.MIN_VALUE};
                            for (int step = 0; step < 500 && results.getChildCount() != 0; step++) {
                                int index = wanted - results.getFirstVisiblePosition();
                                if (index >= 0 && index < results.getChildCount()) {
                                    int shift = results.getChildAt(index).getTop() - (results.getPaddingTop() + target);
                                    // One call moves at most the list's height less its padding, which a tall header
                                    // (large text) can make shorter than the distance: repeat until the row is in place.
                                    if (shift == 0 || shift == lastShift[0]) break;
                                    lastShift[0] = shift;
                                    results.scrollListBy(shift);
                                    continue;
                                }
                                int before = results.getFirstVisiblePosition();
                                results.scrollListBy(index < 0 ? -results.getHeight() / 2 : results.getHeight() / 2);
                                if (results.getFirstVisiblePosition() == before && index >= 0) break;
                            }
                            place.run();
                            settled[0] = true;
                            if (unsettledList == results) unsettledList = null;
                        });
                    }
                });
            });
        });
        results.setOnScrollChangeListener((view, x, y, oldX, oldY) -> place.run());
        stack.addOnLayoutChangeListener((view, left, top, right, bottom, oldLeft, oldTop, oldRight, oldBottom) -> place.run());
        // Until the list is padded by the header's height, a frame would show rows under the header and then jump.
        android.view.ViewTreeObserver.OnPreDrawListener[] guard = new android.view.ViewTreeObserver.OnPreDrawListener[1];
        int[] skipped = {0};
        // The window's own observer: a detached view's observer would never release the listener.
        android.view.ViewTreeObserver observer = getWindow().getDecorView().getViewTreeObserver();
        guard[0] = () -> {
            boolean ready = header.getHeight() > 0 && settled[0];
            // Never hold the screen for long: give up after a few frames.
            if (ready || list != results || ++skipped[0] > 5) {
                if (observer.isAlive()) observer.removeOnPreDrawListener(guard[0]);
                return true;
            }
            return false;
        };
        observer.addOnPreDrawListener(guard[0]);
    }

    private void updateBrand() {
        if (brandLabel == null) return;
        boolean named = false;
        if (brandName != null && pageHeading != null && pageHeading.isAttachedToWindow()) {
            int[] heading = new int[2];
            int[] bar = new int[2];
            pageHeading.getLocationInWindow(heading);
            brandLabel.getLocationInWindow(bar);
            named = heading[1] + pageHeading.getHeight() / 2 < bar[1] + brandLabel.getHeight();
        }
        CharSequence text = named ? brandName : "";
        if (!TextUtils.equals(brandLabel.getText(), text)) brandLabel.setText(text);
    }

    private ListView makeCatalogList() {
        ListView view = new ListView(this);
        view.setDivider(null);
        return view;
    }

    private GridView makeAlbumGrid() {
        GridView grid = new GridView(this);
        grid.setNumColumns(GridView.AUTO_FIT);
        grid.setColumnWidth(dp(132));
        grid.setStretchMode(GridView.STRETCH_COLUMN_WIDTH);
        grid.setHorizontalSpacing(dp(12));
        grid.setVerticalSpacing(dp(14));
        // A square cover plus its two text lines must fit the visible height (short landscape screens),
        // so add columns until a whole tile fits.
        grid.addOnLayoutChangeListener((view, left, top, right, bottom, oldLeft, oldTop, oldRight, oldBottom) -> {
            // The page header scrolls away with the grid, so the whole grid height is usable.
            int width = right - left - grid.getPaddingLeft() - grid.getPaddingRight();
            int height = bottom - top - dp(10);
            if (width <= 0 || height <= 0 || right - left == oldRight - oldLeft && bottom - top == oldBottom - oldTop) return;
            int spacing = dp(12);
            int cover = Math.max(dp(72), height - dp(76));
            int natural = Math.max(1, (width + spacing) / (dp(132) + spacing));
            int fitting = (int) Math.ceil((width + spacing) / (double) (cover + spacing));
            // Below about 88 dp a cover is no longer recognisable and its name is cut to a few letters;
            // past that point the tile may be taller than the grid, which then scrolls instead.
            int readable = Math.max(1, (width + spacing) / (dp(88) + spacing));
            int columns = Math.max(natural, Math.min(fitting, readable));
            int wanted = columns == natural ? GridView.AUTO_FIT : columns;
            if (grid.getNumColumns() != columns || wanted == GridView.AUTO_FIT) {
                grid.post(() -> grid.setNumColumns(wanted));
            }
        });
        return grid;
    }

    private TextView moreButton;

    private void addPagination() {
        nearListEnd = false;
        moreButton = button("Cargar más", false, this::loadMore);
        LinearLayout.LayoutParams placement = new LinearLayout.LayoutParams(-1, dp(48));
        placement.topMargin = dp(4);
        listArea.addView(moreButton, placement);
        updateMore();
        list.setOnScrollListener(new AbsListView.OnScrollListener() {
            private int scrollState = SCROLL_STATE_IDLE;

            @Override public void onScrollStateChanged(AbsListView view, int state) {
                scrollState = state;
            }

            @Override public void onScroll(AbsListView view, int first, int visible, int total) {
                if (view != list || visible == 0) return;
                int remaining = total - first - visible;
                if (remaining <= PREFETCH_ITEMS && !nearListEnd) {
                    nearListEnd = true;
                    updateMore();
                } else if (remaining > PREFETCH_ITEMS * 2 && nearListEnd) {
                    nearListEnd = false;
                    updateMore();
                }
                if (scrollState != SCROLL_STATE_IDLE && !pageLoadFailed && remaining <= PREFETCH_ITEMS) {
                    loadMore();
                }
            }
        });
    }

    private void loadMore() {
        if (!started || !page.more || pendingLoad != null) return;
        pageLoadFailed = false;
        load(LoadMode.NEXT_PAGE);
        updateMore();
    }

    private void updateMore() {
        boolean loading = loadTask != null;
        moreButton.setText(loading ? "Cargando…" : pageLoadFailed ? "Reintentar" : "Cargar más");
        moreButton.setEnabled(!loading);
        moreButton.setVisibility(page.more && (nearListEnd || pageLoadFailed || loading) ? View.VISIBLE : View.GONE);
    }

    private void addDetail(Navidrome.Item item, List<Navidrome.Item> children) {
        LinearLayout metadata = line();
        metadata.setPadding(0, dp(8), 0, dp(8));
        boolean playlist = item.kind == Navidrome.Kind.PLAYLIST;
        boolean showCover = item.kind == Navidrome.Kind.ALBUM || playlist && !item.cover.isEmpty();
        if (showCover) {
            AlbumArtwork.CoverView image = artwork.new CoverView(this, ACCENT);
            image.setBackground(round(SURFACE, 15));
            metadata.addView(image, new LinearLayout.LayoutParams(dp(96), dp(96)));
            image.bind(api, item.cover, dp(96));
        }
        LinearLayout text = column();
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(0, -2, 1);
        params.leftMargin = showCover ? dp(14) : 0;
        String subtitle = playlist ? item.owner : item.artist;
        if (item.kind == Navidrome.Kind.ALBUM && !item.artistId.isEmpty() && !subtitle.isEmpty()) {
            // A plain link, not a button inside the header: the artist's name in the accent colour.
            TextView artistLink = label(subtitle, 17, ACCENT);
            artistLink.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
            artistLink.setOnClickListener(v -> openDetail(Section.ARTIST, item.artistId, subtitle));
            artistLink.setBackground(touch(Color.TRANSPARENT, 8));
            artistLink.setFocusable(true);
            artistLink.setAccessibilityDelegate(BUTTON_ACCESSIBILITY);
            artistLink.setContentDescription("Ver artista " + subtitle);
            artistLink.setGravity(Gravity.CENTER_VERTICAL | Gravity.START);
            artistLink.setMaxLines(2);
            artistLink.setEllipsize(TextUtils.TruncateAt.END);
            artistLink.setMinHeight(dp(48));
            text.addView(artistLink, new LinearLayout.LayoutParams(-1, -2));
        } else if (playlist && !subtitle.isEmpty()) {
            // Name what the bare user name is: the owner of the list.
            text.addView(label("De " + subtitle, 14, MUTED));
        } else if (!subtitle.isEmpty()) {
            text.addView(label(subtitle, 18, TEXT));
        }
        String info = switch (item.kind) {
            case ARTIST -> item.count == 1 ? "1 álbum" : item.count + " álbumes";
            case PLAYLIST -> songCount(item.count) + (item.seconds > 0 ? "  ·  " + totalTime(item.seconds) : "");
            default -> songCount(item.count) + (item.year > 0 ? "  ·  " + item.year : "");
        };
        detailInfo = label(info, 14, MUTED);
        text.addView(detailInfo);
        metadata.addView(text, params);
        if (item.kind == Navidrome.Kind.ARTIST || item.kind == Navidrome.Kind.ALBUM) {
            detailFavorite = iconButton(R.drawable.ic_favorites, "Añadir a favoritas", () -> changeFavorite(item));
            bindFavorite(detailFavorite, item);
            metadata.addView(detailFavorite, new LinearLayout.LayoutParams(dp(48), dp(48)));
        }
        rootBody.addView(metadata);
        List<Navidrome.Item> albums = item.kind == Navidrome.Kind.ARTIST
                ? itemsOfKind(children, Navidrome.Kind.ALBUM) : Collections.emptyList();
        if (!albums.isEmpty()) {
            // The whole artist at once, in the order of the albums below, or shuffled.
            LinearLayout actions = line();
            actions.setPadding(0, dp(4), 0, dp(4));
            actions.addView(iconTextButton(R.drawable.ic_play, "Reproducir", true, () -> playArtist(albums, false)),
                    new LinearLayout.LayoutParams(-2, dp(48)));
            LinearLayout.LayoutParams second = new LinearLayout.LayoutParams(dp(48), dp(48));
            second.leftMargin = dp(10);
            actions.addView(roundIconButton(R.drawable.ic_shuffle, "Aleatorio", () -> playArtist(albums, true)), second);
            rootBody.addView(actions);
        }
        if (item.kind == Navidrome.Kind.ARTIST) {
            LinearLayout related = line();
            related.addView(chip(Section.SIMILAR.label, false, () -> openSimilarSongs(item.id, item.name)),
                    new LinearLayout.LayoutParams(-2, -2));
            rootBody.addView(related);
        }
    }

    private static String songCount(int count) {
        return count == 1 ? "1 canción" : count + " canciones";
    }

    private void changeFavorite(Navidrome.Item item) {
        FavoriteKey key = new FavoriteKey(item.kind, item.id);
        if (!changingFavorites.add(key)) return;
        Navidrome account = api;
        boolean enable = !item.starred;
        redrawFavorites();
        changes.execute(() -> {
            String problem = null;
            try {
                account.star(item.kind, item.id, enable);
            } catch (Exception e) {
                problem = connectionError(e);
            }
            String failure = problem;
            main.post(() -> {
                if (isDestroyed() || account != api) return;
                changingFavorites.remove(key);
                if (failure != null) {
                    toast(failure);
                } else {
                    item.starred = enable;
                    changes.execute(() -> {
                        try {
                            libraryPreview.updateFavorites(account.identity, item, enable);
                        } catch (IOException ignored) {
                            // The server has already applied the favorite change.
                        }
                        try {
                            libraryPreview.updateRanking(account.identity, item, enable, System.currentTimeMillis());
                        } catch (IOException ignored) {
                            // A later refresh will replace the ranking snapshot.
                        }
                    });
                    if (page != null) reflectFavorite(page, item, enable);
                    for (Page cached : pages.snapshot().values()) {
                        if (cached != page) reflectFavorite(cached, item, enable);
                    }
                    updateFavoritePage(item, enable);
                    if (!enable && !setup && destination.section == Section.FAVORITES) offerFavoriteUndo(item);
                }
                redrawFavorites();
            });
        });
    }

    // The row vanishes from Favoritas at once, so a mistaken tap can be taken back for a few seconds.
    private void offerFavoriteUndo(Navidrome.Item item) {
        dismissFavoriteUndo();
        LinearLayout bar = line();
        bar.setPadding(dp(14), dp(4), dp(4), dp(4));
        bar.setBackground(round(SURFACE, 12));
        bar.setElevation(dp(6));
        String name = item.name.isEmpty() ? "" : " " + item.name;
        // Songs are feminine in Spanish («canción»); albums and artists are not.
        String removedWord = item.kind == Navidrome.Kind.SONG ? "Quitada" : "Quitado";
        TextView removed = label(removedWord + " de favoritas:" + name, 14, TEXT);
        removed.setMaxLines(2);
        removed.setEllipsize(TextUtils.TruncateAt.END);
        bar.addView(removed, new LinearLayout.LayoutParams(0, -2, 1));
        bar.addView(button("Deshacer", false, () -> {
            dismissFavoriteUndo();
            if (!item.starred) changeFavorite(item);
        }), new LinearLayout.LayoutParams(-2, -2));
        View decor = getWindow().getDecorView();
        int width = Math.min(decor.getWidth() - dp(32), dp(480));
        PopupWindow popup = new PopupWindow(bar, width, -2, false);
        popup.setTouchable(true);
        popup.setOutsideTouchable(false);
        popup.showAtLocation(decor, Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL, 0, undoOffset());
        favoriteUndo = popup;
        // The page is rebuilt right after the removal, so the bottom bars only get their place on a later layout.
        decor.getViewTreeObserver().addOnGlobalLayoutListener(placeFavoriteUndo);
        bar.announceForAccessibility(removed.getText() + ". Deshacer disponible");
        main.postDelayed(hideFavoriteUndo, undoTimeout());
    }

    // Sit above whatever holds the bottom of the screen: the player or the section tabs.
    private int undoOffset() {
        View decor = getWindow().getDecorView();
        int above = decor.getHeight();
        for (View edge : new View[] {playerPanel, navigationBar}) {
            if (edge == null || edge.getVisibility() != View.VISIBLE || edge.getHeight() == 0) continue;
            int[] at = new int[2];
            edge.getLocationInWindow(at);
            if (at[1] > 0) above = Math.min(above, at[1]);
        }
        return decor.getHeight() - above + dp(8);
    }

    private void placeFavoriteUndo() {
        if (favoriteUndo != null && favoriteUndo.isShowing()) favoriteUndo.update(0, undoOffset(), -1, -1);
    }

    // Eight seconds, or longer if the person asked the system for more time to act.
    private long undoTimeout() {
        if (Build.VERSION.SDK_INT < 29) return 8_000;
        return getSystemService(android.view.accessibility.AccessibilityManager.class).getRecommendedTimeoutMillis(8_000,
                android.view.accessibility.AccessibilityManager.FLAG_CONTENT_TEXT
                        | android.view.accessibility.AccessibilityManager.FLAG_CONTENT_CONTROLS);
    }

    private void dismissFavoriteUndo() {
        main.removeCallbacks(hideFavoriteUndo);
        getWindow().getDecorView().getViewTreeObserver().removeOnGlobalLayoutListener(placeFavoriteUndo);
        if (favoriteUndo != null) favoriteUndo.dismiss();
        favoriteUndo = null;
    }

    private void redrawFavorites() {
        if (rows != null) rows.notifyDataSetChanged();
        if (detailFavorite != null && page != null && page.parent != null) bindFavorite(detailFavorite, page.parent);
    }

    private void bindFavorite(ImageButton button, Navidrome.Item item) {
        String name = item.name.isEmpty() ? "" : item.name + " ";
        updateIcon(button, item.starred ? R.drawable.ic_favorite_filled : R.drawable.ic_favorites,
                item.starred ? "Quitar " + name + "de favoritas" : "Añadir " + name + "a favoritas");
        button.setImageTintList(item.starred ? ACTIVE_FAVORITE_TINT : FAVORITE_TINT);
        button.setEnabled(!changingFavorites.contains(new FavoriteKey(item.kind, item.id)));
    }

    private void updateFavoritePage(Navidrome.Item item, boolean enabled) {
        boolean visible = !setup && destination.section == Section.FAVORITES;
        Page favorites = visible ? page : pages.get(FAVORITES_PAGE);
        if (favorites != null) {
            List<Navidrome.Item> updated = FavoriteItems.update(favorites.items, item, enabled);
            if (updated != favorites.items) {
                Page adjusted = new Page(favorites.parent, updated, false, favorites.loadedAt, favorites.saved, ArtistIndex.EMPTY);
                if (!favorites.saved) pages.put(FAVORITES_PAGE, adjusted);
                if (visible) {
                    rememberScroll();
                    showPage(adjusted);
                }
            }
        }
        // A read already in flight may have started before this edit reached Navidrome.
        if (visible && pendingLoad != null) load(LoadMode.FIRST_PAGE);
    }

    private static void reflectFavorite(Page target, Navidrome.Item changed, boolean enabled) {
        if (target.parent != null && FavoriteItems.matches(target.parent, changed)) target.parent.starred = enabled;
        for (Navidrome.Item item : target.items) {
            if (FavoriteItems.matches(item, changed)) item.starred = enabled;
        }
    }

    private static List<Navidrome.Item> songs(List<Navidrome.Item> items) {
        return itemsOfKind(items, Navidrome.Kind.SONG);
    }

    private static List<Navidrome.Item> itemsOfKind(List<Navidrome.Item> items, Navidrome.Kind kind) {
        ArrayList<Navidrome.Item> selected = new ArrayList<>();
        for (Navidrome.Item item : items) if (item.kind == kind) selected.add(item);
        return selected;
    }

    private void showTrackOptions(Navidrome.Item item) {
        ArrayList<TrackAction> actions = new ArrayList<>();
        actions.add(new TrackAction("Reproducir a continuación", () -> addToQueue(item, true)));
        actions.add(new TrackAction("Añadir al final", () -> addToQueue(item, false)));
        actions.add(new TrackAction("Añadir a una lista", () -> openPlaylistPicker(item)));
        addSongNavigation(actions, item, () -> {});
        if (canOpenSimilarSongs(item)) {
            actions.add(new TrackAction(Section.SIMILAR.label, () -> openSimilarSongs(item.artistId, item.artist)));
        }
        new AlertDialog.Builder(this).setTitle(item.name)
                .setItems(trackActionLabels(actions), (dialog, option) -> actions.get(option).invoke.run())
                .setNegativeButton("Cerrar", null)
                .show();
    }

    private static String[] trackActionLabels(List<TrackAction> actions) {
        String[] labels = new String[actions.size()];
        for (int i = 0; i < labels.length; i++) labels[i] = actions.get(i).label;
        return labels;
    }

    private void addSongNavigation(List<TrackAction> actions, Navidrome.Item item, Runnable beforeOpen) {
        if (canOpenSongAlbum(item)) actions.add(new TrackAction("Ver álbum", () -> {
            beforeOpen.run();
            openSongAlbum(item);
        }));
        if (canOpenSongArtist(item)) actions.add(new TrackAction("Ver artista", () -> {
            beforeOpen.run();
            openSongArtist(item);
        }));
    }

    private boolean canOpenSongAlbum(Navidrome.Item song) {
        return !song.albumId.isEmpty() && (destination.section != Section.ALBUM || !destination.id.equals(song.albumId));
    }

    private void openSongAlbum(Navidrome.Item song) {
        openDetail(Section.ALBUM, song.albumId, song.album.isEmpty() ? Section.ALBUM.label : song.album);
    }

    private boolean canOpenSongArtist(Navidrome.Item song) {
        return !song.artistId.isEmpty() && (destination.section != Section.ARTIST
                || !song.artistId.equals(destination.id));
    }

    private void openSongArtist(Navidrome.Item song) {
        openDetail(Section.ARTIST, song.artistId, song.artist.isEmpty() ? Section.ARTIST.label : song.artist);
    }

    private boolean canOpenSimilarSongs(Navidrome.Item song) {
        return !song.artistId.isEmpty() && (destination.section != Section.SIMILAR
                || !song.artistId.equals(destination.id));
    }

    private void openSimilarSongs(String artistId, String name) {
        expanded = false;
        openDetail(Section.SIMILAR, artistId, name);
    }

    private void openPlaylistPicker(Navidrome.Item song) {
        expanded = false;
        openDetail(Section.PLAYLIST_PICKER, song.id, song.name);
    }

    private void addToServerPlaylist(Navidrome.Item playlist) {
        Destination picker = destination;
        saveToServerPlaylist(playlist.id, playlist.name, account -> account.addToPlaylist(playlist.id, picker.id));
    }

    private void showNewPlaylist() {
        Destination picker = destination;
        showPlaylistName("Nueva lista", "", title -> {
            if (destination == picker) saveToServerPlaylist("", title, account -> account.createPlaylist(title, picker.id));
        });
    }

    private AlertDialog showPlaylistName(String dialogTitle, String description, Consumer<String> create) {
        LinearLayout form = column();
        form.setPadding(dp(20), dp(10), dp(20), 0);
        if (!description.isEmpty()) form.addView(label(description, 15, MUTED));
        EditText name = input("Nombre de la lista", InputType.TYPE_CLASS_TEXT, "");
        name.setFilters(new InputFilter[] {new InputFilter.LengthFilter(120)});
        form.addView(name, new LinearLayout.LayoutParams(-1, dp(52)));
        AlertDialog dialog = new AlertDialog.Builder(this).setTitle(dialogTitle).setView(form)
                .setNegativeButton("Cancelar", null).setPositiveButton("Crear", null).create();
        // The dialog's only task is typing a name, so open the keyboard with it.
        dialog.getWindow().setSoftInputMode(android.view.WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_VISIBLE);
        dialog.show();
        android.widget.Button createButton = dialog.getButton(AlertDialog.BUTTON_POSITIVE);
        // An empty name keeps Crear disabled instead of a setError popup that covers the buttons.
        createButton.setTextColor(new ColorStateList(
                new int[][] {{-android.R.attr.state_enabled}, {}}, new int[] {DIMMED, ACCENT}));
        createButton.setEnabled(false);
        name.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence text, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence text, int start, int before, int count) {
                createButton.setEnabled(!text.toString().trim().isEmpty());
            }
            @Override public void afterTextChanged(Editable text) {}
        });
        createButton.setOnClickListener(v -> {
            String title = name.getText().toString().trim();
            if (title.isEmpty()) return;
            create.accept(title);
            dialog.dismiss();
        });
        name.requestFocus();
        return dialog;
    }

    @FunctionalInterface
    private interface PlaylistWrite {
        void run(Navidrome account) throws IOException;
    }

    private void saveToServerPlaylist(String playlistId, String name, PlaylistWrite write) {
        Navidrome account = api;
        Destination picker = destination;
        if (!savingPlaylistSongs.add(picker.id)) return;
        setPlaylistPickerBusy(true);
        changes.execute(() -> {
            String failure = null;
            try {
                write.run(account);
            } catch (IOException error) {
                failure = connectionError(error);
            }
            String problem = failure;
            main.post(() -> {
                if (isDestroyed() || account != api) return;
                savingPlaylistSongs.remove(picker.id);
                boolean stillChoosing = !setup && destination == picker;
                boolean choosingSameSong = !setup && destination.section == Section.PLAYLIST_PICKER
                        && destination.id.equals(picker.id);
                if (choosingSameSong) setPlaylistPickerBusy(false);
                if (problem != null) {
                    toast(problem);
                    return;
                }
                pages.remove(new Destination(Section.PLAYLISTS, "", Section.PLAYLISTS.label));
                for (Destination cached : pages.snapshot().keySet()) {
                    if (cached.section == Section.PLAYLIST && cached.id.equals(playlistId)) pages.remove(cached);
                }
                toast(playlistId.isEmpty() ? "Lista creada: " + name : "Añadida a " + name);
                if (stillChoosing && !history.isEmpty()) {
                    navigate(history.pop(), true);
                } else if (!setup && started && (destination.section == Section.PLAYLISTS
                        || choosingSameSong && playlistId.isEmpty()
                        || destination.section == Section.PLAYLIST && destination.id.equals(playlistId))) {
                    refreshCurrentPage();
                }
            });
        });
    }

    private void setPlaylistPickerBusy(boolean busy) {
        if (list != null) list.setEnabled(!busy);
        if (newPlaylistButton != null) newPlaylistButton.setEnabled(!busy);
    }

    private void addToQueue(Navidrome.Item item, boolean next) {
        Navidrome account = api;
        Runnable action = () -> {
            if (api != account) return;
            ListenableFuture<SessionResult> result = controller.sendCustomCommand(
                    QueueCommand.INSERT, QueueCommand.insert(account, item, next));
            result.addListener(() -> {
                if (!started || isDestroyed() || api != account) return;
                try {
                    if (result.get().resultCode == SessionResult.RESULT_SUCCESS) {
                        toast(next ? "Añadida como siguiente canción" : "Añadida al final de la cola");
                        return;
                    }
                } catch (Exception ignored) {
                    // Report the same error if the session returns an error or disconnects.
                }
                toast("No se pudo añadir la canción a la cola.");
            }, command -> main.post(command));
        };
        if (queuePreparation != null) queuedEdits.add(action);
        else runPlaybackAction(action);
    }

    private void runPlaybackAction(Runnable action) {
        if (controller != null) {
            action.run();
        } else {
            Runnable previous = pendingPlayback;
            pendingPlayback = () -> {
                if (previous != null) previous.run();
                action.run();
            };
            connectPlayer();
        }
    }

    private void cancelQueuePreparation() {
        queueGeneration++;
        queuedEdits.clear();
        if (queuePreparation != null) {
            queuePreparation.cancel(true);
            if (queuePreparation instanceof Runnable scheduled) playlistPreparation.remove(scheduled);
            queuePreparation = null;
        }
    }

    private void play(List<Navidrome.Item> tracks, int index, boolean random) {
        if (tracks.isEmpty()) return;
        cancelQueuePreparation();
        pendingPlayback = null;
        Navidrome account = api;
        if (tracks.size() <= INLINE_QUEUE_SIZE) {
            startPreparedQueue(account, makeQueue(account, tracks), index, random);
            return;
        }

        int generation = queueGeneration;
        queuePreparation = playlistPreparation.submit(() -> {
            List<MediaItem> items = makeQueue(account, tracks);
            if (items == null) return;
            main.post(() -> {
                if (generation != queueGeneration || !started || account != api) return;
                queuePreparation = null;
                startPreparedQueue(account, items, index, random);
                for (Runnable edit : queuedEdits) runPlaybackAction(edit);
                queuedEdits.clear();
                updatePlayer();
            });
        });
        if (controller == null) connectPlayer();
        updatePlayer();
    }

    /** Queues every song of an artist's albums; fetching them can take a while, so it can be cancelled. */
    private void playArtist(List<Navidrome.Item> albums, boolean random) {
        if (albums.isEmpty()) return;
        cancelQueuePreparation();
        pendingPlayback = null;
        Navidrome account = api;
        int generation = queueGeneration;
        queuePreparation = playlistPreparation.submit(() -> {
            ArrayList<Navidrome.Item> tracks = new ArrayList<>();
            try {
                for (Navidrome.Item album : albums) {
                    if (Thread.currentThread().isInterrupted()) return;
                    tracks.addAll(songs(account.album(album.id).items));
                }
            } catch (IOException e) {
                String problem = connectionError(e);
                main.post(() -> {
                    if (generation != queueGeneration || account != api) return;
                    queuePreparation = null;
                    updatePlayer();
                    toast(problem);
                });
                return;
            }
            List<MediaItem> items = makeQueue(account, tracks);
            if (items == null) return;
            main.post(() -> {
                if (generation != queueGeneration || !started || account != api) return;
                queuePreparation = null;
                if (items.isEmpty()) {
                    toast("Este artista no tiene canciones.");
                } else {
                    startPreparedQueue(account, items, 0, random);
                    for (Runnable edit : queuedEdits) runPlaybackAction(edit);
                }
                queuedEdits.clear();
                updatePlayer();
            });
        });
        if (controller == null) connectPlayer();
        updatePlayer();
    }

    private static List<MediaItem> makeQueue(Navidrome account, List<Navidrome.Item> tracks) {
        ArrayList<MediaItem> items = new ArrayList<>(tracks.size());
        for (Navidrome.Item track : tracks) {
            if (Thread.currentThread().isInterrupted()) return null;
            items.add(MusicTrack.item(account.identity, track.id, track.name, track.artist, track.album,
                    track.cover, track.albumId, track.artistId, track.seconds));
        }
        return items;
    }

    private void startPreparedQueue(Navidrome account, List<MediaItem> queue, int index, boolean random) {
        if (queue == null) return;
        runPlaybackAction(() -> {
            if (account != api) return;
            controller.setShuffleModeEnabled(random);
            if (random) controller.setMediaItems(queue, true);
            else controller.setMediaItems(queue, index, 0);
            controller.prepare();
            controller.play();
        });
    }

    private LinearLayout rootBody;
    // Where lists, pagination and status messages go: rootBody, or the right pane in short landscape screens.
    private LinearLayout listArea;

    private void screen() {
        createRoot();
        list = null;
        rows = null;
        rankStatus = null;
        refreshTrackListButton = null;
        detailFavorite = null;
        detailInfo = null;
        newPlaylistButton = null;
        searchBody = null;
        searchInput = null;
        searchFilters = null;
        dragging = false;
        boolean detail = destination.section == Section.ALBUM || destination.section == Section.ARTIST
                || destination.section == Section.PLAYLIST;
        LinearLayout header = line();
        boolean nested = detail || !history.isEmpty() && (destination.section == Section.SEARCH
                || destination.section == Section.DISCOVERY || destination.section == Section.GENRES
                || destination.section == Section.SIMILAR
                || destination.section == Section.PLAYLIST_PICKER);
        if (nested) {
            header.addView(iconButton(R.drawable.ic_back, "Volver", this::onBackPressed), new LinearLayout.LayoutParams(dp(48), dp(48)));
        }
        // The bar stays quiet: the page's own title shows here only once its large heading scrolls away.
        TextView brand = label("", 17, TEXT);
        brand.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        brand.setSingleLine(true);
        brand.setEllipsize(TextUtils.TruncateAt.END);
        brandLabel = brand;
        brand.setPadding(nested ? dp(9) : 0, 0, 0, 0);
        header.addView(brand, new LinearLayout.LayoutParams(0, -2, 1));
        if (destination.section != Section.SEARCH) {
            header.addView(iconButton(R.drawable.ic_search, "Buscar", () -> {
                history.push(destination);
                navigate(new Destination(Section.SEARCH, "", "Buscar"), true);
                EditText query = searchInput;
                if (recentSearches.list(api.identity).isEmpty() && query.requestFocus()) query.post(() -> {
                    if (query.isAttachedToWindow()) getSystemService(InputMethodManager.class)
                            .showSoftInput(query, InputMethodManager.SHOW_IMPLICIT);
                });
            }), new LinearLayout.LayoutParams(dp(48), dp(48)));
        }
        header.addView(iconButton(R.drawable.ic_settings, "Ajustes", this::showSettings),
                new LinearLayout.LayoutParams(dp(48), dp(48)));
        root.addView(header, new LinearLayout.LayoutParams(-1, dp(58)));

        android.content.res.Configuration config = getResources().getConfiguration();
        boolean split = config.orientation == android.content.res.Configuration.ORIENTATION_LANDSCAPE
                && config.screenHeightDp < 480;
        rootBody = column();
        if (split) {
            // Short landscape screens cannot stack the page header above the list, so show them side by side.
            LinearLayout panes = new LinearLayout(this);
            ScrollView intro = new ScrollView(this);
            // Fade the cut edge so it is clear the pane scrolls to more controls.
            intro.setVerticalFadingEdgeEnabled(true);
            intro.setFadingEdgeLength(dp(28));
            intro.addView(rootBody);
            panes.addView(intro, new LinearLayout.LayoutParams(0, -1, 1));
            listArea = column();
            LinearLayout.LayoutParams results = new LinearLayout.LayoutParams(0, -1, 1.25f);
            results.leftMargin = dp(16);
            panes.addView(listArea, results);
            root.addView(panes, new LinearLayout.LayoutParams(-1, 0, 1));
        } else {
            listArea = rootBody;
            root.addView(rootBody, new LinearLayout.LayoutParams(-1, 0, 1));
        }
        String title = destination.section == Section.PLAYLIST_PICKER || destination.section == Section.SIMILAR
                ? destination.section.label
                : detail && page != null && page.parent != null ? page.parent.name : destination.label;
        TextView heading = label(title, 32, TEXT);
        heading.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        // Album and playlist names tell editions apart, so a detail page has room for long ones in full.
        heading.setMaxLines(detail ? 4 : 2);
        heading.setEllipsize(TextUtils.TruncateAt.END);
        heading.setPadding(0, dp(8), 0, dp(10));
        // With very large fonts a long title shares its row with a button; shrink it rather than split a word.
        keepWordsWhole(heading);
        // Screen readers can jump between headings to find their way around a page.
        if (Build.VERSION.SDK_INT >= 28) heading.setAccessibilityHeading(true);
        // A titled pane is announced by screen readers when it appears, so arriving at a page says which one.
        if (Build.VERSION.SDK_INT >= 28) rootBody.setAccessibilityPaneTitle(title);
        searchHeading = destination.section == Section.SEARCH ? heading : null;
        pageHeading = heading;
        brandName = title;
        if (searchHeading != null && keyboardShown) searchHeading.setVisibility(View.GONE);
        if (destination.section == Section.ALBUMS || destination.section == Section.DISCOVERY
                || destination.section == Section.SIMILAR) {
            LinearLayout libraryHeading = line();
            libraryHeading.addView(heading, new LinearLayout.LayoutParams(0, -2, 1));
            if (destination.section == Section.SIMILAR) {
                libraryHeading.addView(iconButton(R.drawable.ic_refresh, "Actualizar canciones relacionadas",
                        () -> {
                            if (pendingLoad == null) refreshCurrentPage();
                        }), new LinearLayout.LayoutParams(dp(48), dp(48)));
            } else {
                boolean discovery = destination.section == Section.DISCOVERY;
                libraryHeading.addView(iconButton(R.drawable.ic_dice, discovery ? "Otra selección" : "Canciones al azar",
                        discovery ? this::refreshCurrentPage : this::openDiscovery), new LinearLayout.LayoutParams(dp(48), dp(48)));
                // The same refresh control as the other lists, instead of only inside the order dialog.
                if (!discovery) {
                    libraryHeading.addView(iconButton(R.drawable.ic_refresh, "Actualizar álbumes", () -> {
                        if (pendingLoad == null) refreshCurrentPage();
                    }), new LinearLayout.LayoutParams(dp(48), dp(48)));
                }
            }
            rootBody.addView(libraryHeading);
        } else if (destination.section == Section.PLAYLISTS || refreshableTrackList(destination.section)) {
            LinearLayout listHeading = line();
            listHeading.addView(heading, new LinearLayout.LayoutParams(0, -2, 1));
            ImageButton refresh;
            if (refreshableTrackList(destination.section)) {
                String description = destination.section == Section.RANK ? "Actualizar más oídas" : "Actualizar favoritas";
                refreshTrackListButton = iconButton(R.drawable.ic_refresh, description, this::refreshTrackList);
                refresh = refreshTrackListButton;
            } else {
                refresh = iconButton(R.drawable.ic_refresh, "Actualizar listas", this::refreshCurrentPage);
            }
            listHeading.addView(refresh, new LinearLayout.LayoutParams(dp(48), dp(48)));
            rootBody.addView(listHeading);
        } else if (destination.section == Section.ARTISTS && page != null && page.artistIndex.sections().length > 1) {
            LinearLayout artistHeading = line();
            artistHeading.addView(heading, new LinearLayout.LayoutParams(0, -2, 1));
            TextView index = button("A–Z", false, this::showArtistIndex);
            index.setContentDescription("Índice de artistas");
            artistHeading.addView(index, new LinearLayout.LayoutParams(-2, dp(48)));
            rootBody.addView(artistHeading);
        } else {
            rootBody.addView(heading);
        }
        if (destination.section == Section.RANK || destination.section == Section.HISTORY) {
            addHistoryControls();
        }
        if (destination.section == Section.PLAYLIST_PICKER) {
            LinearLayout options = line();
            options.addView(oneLine(destination.label, 15, MUTED), new LinearLayout.LayoutParams(0, -2, 1));
            newPlaylistButton = button("Nueva lista", false, this::showNewPlaylist);
            newPlaylistButton.setEnabled(!savingPlaylistSongs.contains(destination.id));
            options.addView(newPlaylistButton, new LinearLayout.LayoutParams(-2, dp(48)));
            rootBody.addView(options);
        }
        if (destination.section == Section.DISCOVERY) {
            String genre = destination.id.isEmpty() ? "Todos los géneros" : destination.id;
            TextView choose = button(genre + "  ▾", false,
                    () -> openDetail(Section.GENRES, "", Section.GENRES.label));
            choose.setContentDescription(genre + ". Cambiar género");
            choose.setSingleLine(true);
            choose.setEllipsize(TextUtils.TruncateAt.END);
            choose.setGravity(Gravity.CENTER_VERTICAL | Gravity.START);
            rootBody.addView(choose, new LinearLayout.LayoutParams(-1, dp(48)));
        } else if (destination.section == Section.GENRES) {
            rootBody.addView(button("Todos los géneros", false, () -> chooseGenre("")),
                    new LinearLayout.LayoutParams(-1, dp(48)));
        }
        if (destination.section == Section.ALBUMS) addLibraryControls();

        if (destination.section == Section.SEARCH) {
            addSearchField();
            searchBody = column();
            listArea.addView(searchBody, new LinearLayout.LayoutParams(-1, 0, 1));
            rootBody = searchBody;
            listArea = searchBody;
        }

        makePlayer();
        addNavigation();
        updatePlayer();
    }

    private void showArtistIndex() {
        ArtistIndex index = page.artistIndex;
        AbsListView artists = list;
        // Every letter at a glance, rather than a list of single letters that has to be scrolled.
        android.widget.GridLayout letters = new android.widget.GridLayout(this);
        letters.setColumnCount(5);
        letters.setPadding(dp(20), dp(8), dp(20), 0);
        ScrollView scroll = new ScrollView(this);
        scroll.addView(letters);
        AlertDialog dialog = new AlertDialog.Builder(this).setTitle("Índice de artistas").setView(scroll)
                .setNegativeButton("Cerrar", null).create();
        String[] sections = index.sections();
        for (int i = 0; i < sections.length; i++) {
            int section = i;
            TextView letter = button(sections[i], false, () -> {
                dialog.dismiss();
                if (list == artists && artists != null) {
                    artists.setSelectionFromTop(index.firstPosition(section), 0);
                }
            });
            letter.setContentDescription("Artistas por " + sections[i]);
            android.widget.GridLayout.LayoutParams cell = new android.widget.GridLayout.LayoutParams(
                    android.widget.GridLayout.spec(android.widget.GridLayout.UNDEFINED),
                    android.widget.GridLayout.spec(android.widget.GridLayout.UNDEFINED, 1f));
            cell.width = 0;
            cell.height = dp(48);
            cell.setMargins(dp(3), dp(3), dp(3), dp(3));
            letters.addView(letter, cell);
        }
        dialog.show();
    }

    private void addHistoryControls() {
        LinearLayout filters = line();
        boolean recent = destination.section == Section.HISTORY;
        filters.addView(chip("Ranking", !recent, () -> {
            if (recent) select(Section.RANK);
        }), new LinearLayout.LayoutParams(-2, -2));
        LinearLayout.LayoutParams placement = new LinearLayout.LayoutParams(-2, -2);
        placement.leftMargin = dp(8);
        TextView history = chip("Recientes", recent, () -> {
            if (!recent) select(Section.HISTORY);
            else refreshCurrentPage();
        });
        // The short label still says where the history comes from.
        history.setContentDescription("Recientes en este móvil");
        filters.addView(history, placement);
        rootBody.addView(chipScroll(filters));
    }

    private void addFavoriteTabs() {
        LinearLayout filters = line();
        for (FavoriteTab tab : FavoriteTab.values()) {
            boolean selected = tab == favoriteTab;
            TextView control = chip(tab.label, selected, () -> {
                if (tab == favoriteTab) return;
                rememberScroll();
                favoriteTab = tab;
                trackFilterQuery = "";
                showPage(page);
            });
            LinearLayout.LayoutParams placement = new LinearLayout.LayoutParams(-2, -2);
            if (filters.getChildCount() != 0) placement.leftMargin = dp(8);
            filters.addView(control, placement);
        }
        rootBody.addView(chipScroll(filters));
    }

    private void addLibraryControls() {
        LinearLayout filters = line();
        Navidrome.AlbumOrder selected = Navidrome.AlbumOrder.read(destination.id);
        TextView order = flatMenu(R.drawable.ic_sort, selected.label, () -> showAlbumOrders(selected));
        order.setContentDescription("Orden de álbumes. " + selected.label);
        filters.addView(order, new LinearLayout.LayoutParams(0, dp(48), 1));

        if (page != null && !page.items.isEmpty()) filters.addView(albumLayoutButton(), new LinearLayout.LayoutParams(dp(48), dp(48)));
        rootBody.addView(filters);
    }

    private ImageButton albumLayoutButton() {
        // The icon shows the view it switches to; «lista» alone would read as a playlist.
        return iconButton(gridAlbums ? R.drawable.ic_view_list : R.drawable.ic_view_grid,
                gridAlbums ? "Ver álbumes en lista" : "Ver álbumes en cuadrícula", this::changeAlbumLayout);
    }

    /** A borderless choice that opens a menu: icon, current value and a chevron («⇅ Por título ⌄»). */
    private TextView flatMenu(int icon, String value, Runnable click) {
        TextView view = label(value, 14, TEXT);
        view.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        view.setSingleLine(true);
        view.setEllipsize(TextUtils.TruncateAt.END);
        view.setGravity(Gravity.CENTER_VERTICAL | Gravity.START);
        view.setPadding(dp(4), 0, dp(4), 0);
        view.setMinHeight(dp(48));
        int size = dp(20);
        android.graphics.drawable.Drawable start = getDrawable(icon).mutate();
        start.setBounds(0, 0, size, size);
        start.setTint(MUTED);
        android.graphics.drawable.Drawable end = getDrawable(R.drawable.ic_chevron_down).mutate();
        end.setBounds(0, 0, dp(18), dp(18));
        end.setTint(MUTED);
        view.setCompoundDrawablesRelative(start, null, end, null);
        view.setCompoundDrawablePadding(dp(8));
        view.setBackground(touch(Color.TRANSPARENT, 10));
        view.setOnClickListener(v -> click.run());
        view.setFocusable(true);
        view.setAccessibilityDelegate(BUTTON_ACCESSIBILITY);
        return view;
    }

    private void showAlbumOrders(Navidrome.AlbumOrder selected) {
        Navidrome.AlbumOrder[] orders = Navidrome.AlbumOrder.values();
        String[] labels = new String[orders.length];
        for (int i = 0; i < orders.length; i++) labels[i] = orders[i].label;
        new AlertDialog.Builder(this).setTitle("Orden de álbumes")
                .setSingleChoiceItems(labels, selected.ordinal(), (dialog, option) -> {
                    dialog.dismiss();
                    Navidrome.AlbumOrder order = orders[option];
                    if (order == selected) return;
                    libraryPreferences.edit().putString("album_order", order.name()).apply();
                    navigate(albumDestination(order), false);
                })
                .setNeutralButton("Actualizar", (dialog, which) -> refreshCurrentPage())
                .setNegativeButton("Cerrar", null).show();
    }

    private void refreshCurrentPage() {
        if (setup || page == null || list == null) {
            pages.remove(destination);
            navigate(destination, false);
            return;
        }
        quietRefresh = destination;
        list.setAlpha(0.5f);
        load(LoadMode.FIRST_PAGE);
    }

    private void addNavigation() {
        LinearLayout tabs = line();
        tabs.setBackground(round(SURFACE, 20));
        tabs.setPadding(dp(4), dp(3), dp(4), dp(3));
        addTab(tabs, Section.ALBUMS, R.drawable.ic_albums);
        addTab(tabs, Section.ARTISTS, R.drawable.ic_artists);
        addTab(tabs, Section.PLAYLISTS, R.drawable.ic_playlists);
        addTab(tabs, Section.FAVORITES, R.drawable.ic_favorites);
        addTab(tabs, Section.RANK, R.drawable.ic_rank);
        // With large fonts, shrink every label to one shared size instead of splitting or clipping words.
        tabs.addOnLayoutChangeListener((view, left, top, right, bottom, oldLeft, oldTop, oldRight, oldBottom) -> {
            if (right - left == oldRight - oldLeft) return;
            float preferred = android.util.TypedValue.applyDimension(android.util.TypedValue.COMPLEX_UNIT_SP, 12,
                    getResources().getDisplayMetrics());
            float size = preferred;
            android.graphics.Paint paint = new android.graphics.Paint();
            for (int i = 0; i < tabs.getChildCount(); i++) {
                TextView caption = (TextView) ((LinearLayout) tabs.getChildAt(i)).getChildAt(1);
                // Leave a small gap so neighbouring labels never read as one («Favoritas Más oídas»).
                int available = caption.getWidth() - caption.getTotalPaddingLeft() - caption.getTotalPaddingRight() - dp(6);
                paint.set(caption.getPaint());
                // The active tab is bold, so measure every label as bold.
                paint.setFakeBoldText(false);
                paint.setTypeface(Typeface.DEFAULT_BOLD);
                paint.setTextSize(preferred);
                float needed = paint.measureText(caption.getText().toString());
                if (available > 0 && needed > available) size = Math.min(size, preferred * available / needed);
            }
            float shared = Math.max(dp(9), (float) Math.floor(size));
            for (int i = 0; i < tabs.getChildCount(); i++) {
                TextView caption = (TextView) ((LinearLayout) tabs.getChildAt(i)).getChildAt(1);
                if (caption.getTextSize() != shared) {
                    caption.post(() -> caption.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, shared));
                }
            }
        });
        int height = getResources().getConfiguration().fontScale > 1.3f ? 76 : 64;
        LinearLayout.LayoutParams placement = new LinearLayout.LayoutParams(-1, dp(height));
        placement.topMargin = dp(7);
        placement.bottomMargin = dp(8);
        navigationBar = tabs;
        tabs.setVisibility(keyboardShown ? View.GONE : View.VISIBLE);
        root.addView(tabs, placement);
    }

    private void addTab(LinearLayout tabs, Section section, int icon) {
        // The tab the user started from stays active while they go deeper (Artistas → artist → album).
        Section root = history.isEmpty() ? destination.section : history.peekLast().section;
        boolean active = root == section
                || section == Section.ALBUMS && (root == Section.ALBUM
                        || root == Section.DISCOVERY || root == Section.GENRES)
                || section == Section.ARTISTS && (root == Section.ARTIST || root == Section.SIMILAR)
                || section == Section.PLAYLISTS && root == Section.PLAYLIST
                || section == Section.RANK && root == Section.HISTORY;
        LinearLayout tab = column();
        tab.setGravity(Gravity.CENTER);
        tab.setBackground(touch(Color.TRANSPARENT, 15));
        tab.setOnClickListener(v -> select(section));
        tab.setFocusable(true);
        tab.setSelected(active);
        tab.setContentDescription(section.label);
        tab.setAccessibilityDelegate(BUTTON_ACCESSIBILITY);

        ImageView symbol = new ImageView(this);
        symbol.setImageResource(icon);
        symbol.setScaleType(ImageView.ScaleType.CENTER);
        symbol.setImageTintList(ColorStateList.valueOf(active ? BACKGROUND : MUTED));
        if (active) symbol.setBackground(round(ACCENT, 16));
        symbol.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        tab.addView(symbol, new LinearLayout.LayoutParams(dp(46), dp(30)));

        TextView caption = label(section.label, 12, active ? TEXT : MUTED);
        caption.setGravity(Gravity.CENTER);
        caption.setSingleLine(true);
        caption.setTypeface(Typeface.DEFAULT, active ? Typeface.BOLD : Typeface.NORMAL);
        caption.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        tab.addView(caption, new LinearLayout.LayoutParams(-1, -2));
        tabs.addView(tab, new LinearLayout.LayoutParams(0, -1, 1));
    }

    private void addSearchField() {
        searchInput = input("Artista, álbum o canción", InputType.TYPE_CLASS_TEXT, destination.id);
        EditText query = searchInput;
        query.setSelection(query.length());
        query.setFilters(new InputFilter[] {new InputFilter.LengthFilter(RecentSearches.MAX_QUERY_LENGTH)});
        query.setImeOptions(EditorInfo.IME_ACTION_SEARCH | EditorInfo.IME_FLAG_NO_EXTRACT_UI);
        query.setOnEditorActionListener((view, action, event) -> {
            if (action != EditorInfo.IME_ACTION_SEARCH) return false;
            submitSearch(query);
            return true;
        });
        ImageButton clear = iconButton(R.drawable.ic_close, "Borrar búsqueda", () -> {
            query.setText("");
            if (query.requestFocus()) getSystemService(InputMethodManager.class)
                    .showSoftInput(query, InputMethodManager.SHOW_IMPLICIT);
        });
        clear.setVisibility(query.length() == 0 ? View.INVISIBLE : View.VISIBLE);
        rootBody.addView(clearableField(query, clear, 52));

        searchFilters = line();
        searchFilters.setPadding(0, dp(4), 0, 0);
        for (SearchFilter filter : SearchFilter.values()) {
            TextView choice = chip(filter.label, false,
                    () -> requestSearch(query.getText().toString(), filter, true));
            LinearLayout.LayoutParams placement = new LinearLayout.LayoutParams(-2, -2);
            if (searchFilters.getChildCount() != 0) placement.leftMargin = dp(8);
            searchFilters.addView(choice, placement);
        }
        rootBody.addView(chipScroll(searchFilters));
        updateSearchFilters();
        query.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence text, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence text, int start, int before, int count) {
                clear.setVisibility(text.length() == 0 ? View.INVISIBLE : View.VISIBLE);
                if (query == searchInput && searchBody != null) {
                    requestSearch(text.toString(), destination.filter, false);
                }
            }
            @Override public void afterTextChanged(Editable text) {}
        });
    }

    private boolean showRecentSearches() {
        List<String> recent = recentSearches.list(api.identity);
        if (recent.isEmpty()) return false;
        LinearLayout heading = line();
        TextView title = label("Búsquedas recientes", 18, TEXT);
        title.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        if (Build.VERSION.SDK_INT >= 28) title.setAccessibilityHeading(true);
        heading.addView(title, new LinearLayout.LayoutParams(0, -2, 1));
        heading.addView(iconButton(R.drawable.ic_delete, "Borrar búsquedas recientes", () -> {
            recentSearches.clear(api.identity);
            showPage(page);
        }), new LinearLayout.LayoutParams(dp(48), dp(48)));
        rootBody.addView(heading);

        EditText query = searchInput;
        ScrollView scroll = new ScrollView(this);
        LinearLayout terms = column();
        for (String term : recent) {
            // A plain row with a clock, like a list item, rather than a stack of filled buttons.
            TextView choice = label(term, 16, TEXT);
            choice.setOnClickListener(v -> {
                query.setText(term);
                query.setSelection(query.length());
                submitSearch(query);
            });
            choice.setSingleLine(true);
            choice.setEllipsize(TextUtils.TruncateAt.END);
            choice.setGravity(Gravity.CENTER_VERTICAL | Gravity.START);
            Drawable clock = getDrawable(R.drawable.ic_history).mutate();
            clock.setBounds(0, 0, dp(20), dp(20));
            clock.setTint(MUTED);
            choice.setCompoundDrawablesRelative(clock, null, null, null);
            choice.setCompoundDrawablePadding(dp(16));
            choice.setBackground(touch(Color.TRANSPARENT, 10));
            choice.setPaddingRelative(dp(6), 0, dp(6), 0);
            choice.setFocusable(true);
            choice.setAccessibilityDelegate(BUTTON_ACCESSIBILITY);
            terms.addView(choice, new LinearLayout.LayoutParams(-1, dp(52)));
        }
        scroll.addView(terms);
        rootBody.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1));
        return true;
    }

    private void submitSearch(EditText query) {
        hideSearchKeyboard(query);
        String term = query.getText().toString().trim();
        recentSearches.remember(api.identity, term);
        requestSearch(term, destination.filter, true);
    }

    private void hideSearchKeyboard(EditText query) {
        getSystemService(InputMethodManager.class).hideSoftInputFromWindow(query.getWindowToken(), 0);
    }

    private void updateSearchFilters() {
        SearchFilter[] filters = SearchFilter.values();
        for (int i = 0; i < filters.length; i++) {
            TextView choice = (TextView) searchFilters.getChildAt(i);
            boolean selected = filters[i] == destination.filter;
            choice.setSelected(selected);
        }
    }

    private void requestSearch(String text, SearchFilter filter, boolean immediate) {
        String term = text.trim();
        Destination target = new Destination(Section.SEARCH, term, Section.SEARCH.label, filter);
        if (target.equals(destination)) {
            if (immediate && page == null && loadTask == null && !term.isEmpty()) runSearch();
            return;
        }
        rememberScroll();
        cancelLoad();
        pageLoadFailed = false;
        destination = target;
        updateSearchFilters();
        Page cached = pages.get(target);
        if (cached != null && SystemClock.elapsedRealtime() - cached.loadedAt < CACHE_MS) {
            showPage(cached);
        } else if (term.isEmpty()) {
            showPage(new Page(null, Collections.emptyList(), false, SystemClock.elapsedRealtime()));
        } else {
            page = null;
            if (!immediate && term.codePointCount(0, term.length()) < 2) {
                prepareResults();
                message("Escribe al menos dos caracteres o pulsa Buscar.", false, null);
                return;
            }
            if (immediate) {
                runSearch();
            } else {
                prepareResults();
                pendingLoad = LoadMode.FIRST_PAGE;
                main.postDelayed(delayedSearch, SEARCH_DELAY_MS);
            }
        }
    }

    private void runSearch() {
        if (!started || setup || destination.section != Section.SEARCH || destination.id.isEmpty()) return;
        showLoading();
        load(LoadMode.FIRST_PAGE);
    }

    private void showSettings() {
        // The dialog would otherwise open on top of the search keyboard, with its buttons under the keys.
        View focused = getCurrentFocus();
        if (focused != null) getSystemService(InputMethodManager.class).hideSoftInputFromWindow(focused.getWindowToken(), 0);
        // Each option says how it is set now, so it is not necessary to open it to find out.
        Uri server = api == null ? null : Uri.parse(api.server);
        String account = api == null ? "" : api.user + (server == null || server.getAuthority() == null ? ""
                : "  ·  " + server.getAuthority());
        String saving = dataUsage.enabled() ? "Activado en redes medidas  ·  " + dataUsage.meteredQuality().kbps + " kb/s"
                : dataUsage.systemSaver() ? "Por el Ahorro de datos de Android  ·  " + dataUsage.meteredQuality().kbps + " kb/s"
                : "Desactivado";
        ArrayList<CharSequence> items = new ArrayList<>(List.of(settingItem("Servidor Navidrome", account),
                settingItem("Ahorro de datos", saving)));
        if (api != null) items.add(settingItem("Olvidar este servidor", "Borra la contraseña y los datos de este móvil"));
        settingsDialog = new AlertDialog.Builder(this).setTitle("Ajustes")
                .setItems(items.toArray(new CharSequence[0]), (dialog, option) -> {
                    if (option == 0) {
                        rememberScroll();
                        cancelLoad();
                        showSetup("");
                    } else if (option == 1) {
                        showDataSavings();
                    } else {
                        confirmForgetServer();
                    }
                }).setNegativeButton("Cerrar", null).show();
        AlertDialog shown = settingsDialog;
        shown.setOnDismissListener(dialog -> {
            if (settingsDialog == shown) settingsDialog = null;
        });
    }

    private void confirmForgetServer() {
        Uri server = api == null ? null : Uri.parse(api.server);
        String name = server == null || server.getAuthority() == null ? "este servidor" : server.getAuthority();
        new AlertDialog.Builder(this).setTitle("¿Olvidar " + name + "?")
                .setMessage("Se borrarán de este móvil la contraseña, la cola, el historial, las búsquedas recientes "
                        + "y las portadas guardadas. En el servidor no se borra nada.")
                .setPositiveButton("Olvidar", (dialog, which) -> forgetServer())
                .setNegativeButton("Cancelar", null)
                .show();
    }

    private void forgetServer() {
        cancelLoad();
        cancelTrackLookup();
        cancelQueuePreparation();
        pendingPlayback = null;
        MediaController player = controller;
        if (player != null && player.isSessionCommandAvailable(PlaybackService.FORGET_SERVER)) {
            ListenableFuture<SessionResult> result = player.sendCustomCommand(PlaybackService.FORGET_SERVER, Bundle.EMPTY);
            result.addListener(() -> {
                boolean done;
                try {
                    done = result.get().resultCode == SessionResult.RESULT_SUCCESS;
                } catch (Exception e) {
                    done = false;
                }
                finishForgetServer(done);
            }, command -> main.post(command));
        } else {
            finishForgetServer(true);
        }
    }

    /** Deletes again from this side, after any of the activity's own writes, then starts afresh at the setup screen. */
    private void finishForgetServer(boolean serviceDone) {
        if (isDestroyed()) return;
        changes.execute(() -> {
            boolean done = serviceDone;
            try {
                LocalData.forget(this);
            } catch (Exception e) {
                done = false;
            }
            boolean forgotten = done;
            main.post(() -> {
                if (isDestroyed()) return;
                if (!forgotten) {
                    toast("No se pudieron borrar todos los datos. Inténtalo de nuevo.");
                    return;
                }
                toast("Servidor olvidado");
                startActivity(new Intent(this, MainActivity.class)
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK));
                finish();
            });
        });
    }

    private CharSequence settingItem(String title, String state) {
        if (state.isEmpty()) return title;
        android.text.SpannableString item = new android.text.SpannableString(title + "\n" + state);
        int start = title.length() + 1;
        item.setSpan(new android.text.style.RelativeSizeSpan(0.8f), start, item.length(), 0);
        item.setSpan(new android.text.style.ForegroundColorSpan(MUTED), start, item.length(), 0);
        return item;
    }

    private void showDataSavings() {
        LinearLayout content = column();
        content.setPadding(dp(24), dp(12), dp(24), dp(10));
        Switch saver = new Switch(this);
        saver.setText("Ahorrar en redes medidas");
        saver.setMinHeight(dp(48));
        saver.setChecked(dataUsage.enabled());
        content.addView(saver, new LinearLayout.LayoutParams(-1, -2));

        RadioGroup rates = new RadioGroup(this);
        rates.setOrientation(RadioGroup.VERTICAL);
        DataUsage.MeteredQuality selected = dataUsage.meteredQuality();
        for (DataUsage.MeteredQuality quality : DataUsage.MeteredQuality.values()) {
            RadioButton option = new RadioButton(this);
            option.setId(View.generateViewId());
            int megabytesPerHour = Math.round(quality.kbps * 3_600f / 8_000);
            option.setText(quality.kbps + " kb/s · aprox. " + megabytesPerHour + " MB/h");
            option.setMinHeight(dp(48));
            rates.addView(option, new RadioGroup.LayoutParams(-1, -2));
            if (quality == selected) rates.check(option.getId());
            option.setOnClickListener(v -> dataUsage.setMeteredQuality(quality));
        }
        // The options say only a bitrate, so name what they choose.
        LinearLayout quality = column();
        TextView qualityTitle = label("Calidad de la música en redes medidas", 14, TEXT);
        qualityTitle.setPadding(0, dp(12), 0, dp(2));
        if (Build.VERSION.SDK_INT >= 28) qualityTitle.setAccessibilityHeading(true);
        quality.addView(qualityTitle);
        quality.addView(rates);
        boolean system = dataUsage.systemSaver();
        quality.setVisibility(saver.isChecked() || system ? View.VISIBLE : View.GONE);
        if (system) {
            TextView note = label("El Ahorro de datos de Android está activado, así que en redes medidas MMusic ahorra "
                    + "aunque este interruptor esté apagado.", 14, ACCENT);
            note.setPadding(0, dp(4), 0, 0);
            content.addView(note);
        }
        content.addView(quality);
        content.addView(label("En redes medidas, como los datos móviles, se usan las portadas ya guardadas y la "
                + "música se pide con la calidad elegida. El ahorro real depende de que tu servidor pueda reducir la calidad.", 14, MUTED));
        saver.setOnCheckedChangeListener((button, checked) -> {
            dataUsage.setEnabled(checked);
            updateArtworkPolicy();
            quality.setVisibility(checked || system ? View.VISIBLE : View.GONE);
        });
        ScrollView scroll = new ScrollView(this);
        scroll.addView(content);
        new AlertDialog.Builder(this).setTitle("Ahorro de datos").setView(scroll)
                .setPositiveButton("Cerrar", null).show();
    }

    // While the saved account is read: a user who has one should not glimpse an empty connection form.
    private void showStartup() {
        setup = true;
        searchBody = null;
        searchInput = null;
        playerPanel = null;
        main.removeCallbacks(progress);
        main.removeCallbacks(sleepTimerLabel);
        createRoot();
        list = null;
        rows = null;
        root.setGravity(Gravity.CENTER);
        ProgressBar indicator = new ProgressBar(this);
        indicator.setIndeterminateTintList(ColorStateList.valueOf(ACCENT));
        indicator.setContentDescription("Cargando la conexión");
        // Usually the account is ready sooner; the indicator only shows on a slow start.
        indicator.setVisibility(View.INVISIBLE);
        root.addView(indicator, new LinearLayout.LayoutParams(dp(32), dp(32)));
        indicator.postDelayed(() -> indicator.setVisibility(View.VISIBLE), 500);
    }

    private void showSetup(String initialMessage) {
        setup = true;
        searchBody = null;
        searchInput = null;
        playerPanel = null;
        main.removeCallbacks(progress);
        main.removeCallbacks(sleepTimerLabel);
        createRoot();
        list = null;
        rows = null;
        ScrollView scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        root.addView(scroll, new LinearLayout.LayoutParams(-1, -1));
        LinearLayout form = column();
        form.setGravity(Gravity.CENTER_VERTICAL);
        // A short landscape screen keeps the fields in view: a smaller heading and no logo above it.
        boolean shortScreen = getResources().getConfiguration().screenHeightDp < 480;
        form.setPadding(dp(8), shortScreen ? dp(8) : dp(24), dp(8), dp(28));
        // Lines of text stay readable on wide screens instead of running edge to edge.
        int formWidth = getResources().getConfiguration().screenWidthDp > 520 ? dp(480) : -1;
        scroll.addView(form, new FrameLayout.LayoutParams(formWidth, -2, Gravity.CENTER_HORIZONTAL));
        if (!shortScreen) {
            ImageView logo = new ImageView(this);
            logo.setImageResource(R.drawable.ic_music);
            form.addView(logo, new LinearLayout.LayoutParams(dp(56), dp(56)));
        }
        TextView title = label("MMusic", shortScreen ? 26 : 42, TEXT);
        title.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        title.setPadding(0, shortScreen ? 0 : dp(14), 0, dp(4));
        form.addView(title);
        TextView intro = label("Conecta con tu servidor Navidrome", shortScreen ? 15 : 17, MUTED);
        intro.setPadding(0, 0, 0, shortScreen ? dp(8) : dp(22));
        form.addView(intro);

        Bundle draft = formDraft;
        formDraft = null;
        String typedPassword = draft != null && memory.draftPassword()[0] != null ? memory.draftPassword()[0] : "";
        memory.draftPassword()[0] = null;
        EditText url = addField(form, "URL del servidor", "https://musica.ejemplo.com",
                InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_URI,
                draft != null ? draft.getString("url", "") : api == null ? "" : api.server);
        EditText user = addField(form, "Usuario", "Usuario de Navidrome",
                InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_NORMAL,
                draft != null ? draft.getString("user", "") : api == null ? "" : api.user);
        EditText password = addField(form, "Contraseña", "Contraseña de Navidrome",
                InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD, typedPassword);
        setupUrl = url;
        setupUser = user;
        setupPassword = password;
        TextView status = label(initialMessage, 14, MUTED);
        status.setPadding(0, dp(10), 0, dp(10));
        // The screen reader says whether the connection is being checked, worked or failed.
        status.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        TextView connect = button("Conectar", true, () -> {});
        connect.setEnabled(!connecting);
        connect.setOnClickListener(v -> {
            if (connecting) return;
            String secret = password.getText().toString();
            Navidrome account;
            try {
                account = new Navidrome(url.getText().toString(), user.getText().toString(), secret);
            } catch (IllegalArgumentException e) {
                status.setTextColor(ERROR);
                // Name the field that is missing and take the person there.
                EditText missing = user.getText().toString().trim().isEmpty() ? user : secret.isEmpty() ? password : null;
                if (missing != null && !url.getText().toString().trim().isEmpty()) {
                    status.setText(missing == user ? "Introduce el usuario." : "Introduce la contraseña.");
                    missing.requestFocus();
                } else {
                    // Otherwise the address is what is wrong: say so and take the person to that field.
                    status.setText(e.getMessage());
                    url.requestFocus();
                    url.setSelection(url.length());
                }
                return;
            }

            Runnable verify = () -> testConnection(account, secret, connect, status);
            if (account.server.regionMatches(true, 0, "http://", 0, 7)) {
                if (httpWarning != null && httpWarning.isShowing()) return;
                LinearLayout setupRoot = root;
                httpWarning = new AlertDialog.Builder(this).setTitle("Conexión HTTP")
                        .setMessage("Con HTTP, quien comparta la red puede ver lo que escuchas y usar tu cuenta. "
                                + "Úsalo solo en una red local de confianza.")
                        .setNegativeButton("Cancelar", null)
                        .setPositiveButton("Conectar", (dialog, which) -> {
                            // The form may have been replaced while the warning was open.
                            if (!connecting && setup && root == setupRoot) verify.run();
                        }).show();
            } else {
                verify.run();
            }
        });
        password.setImeOptions(EditorInfo.IME_ACTION_GO | EditorInfo.IME_FLAG_NO_EXTRACT_UI);
        password.setOnEditorActionListener((v, action, event) -> {
            if (action != EditorInfo.IME_ACTION_GO) return false;
            connect.performClick();
            return true;
        });
        form.addView(status);
        form.addView(connect, new LinearLayout.LayoutParams(-1, dp(50)));
        if (api != null) {
            LinearLayout.LayoutParams cancel = new LinearLayout.LayoutParams(-1, dp(48));
            cancel.topMargin = dp(8);
            form.addView(button("Volver al catálogo", false, () -> {
                if (!connecting) navigate(destination, true);
            }), cancel);
        }
        if (!connecting) reportFirstContent();
    }

    private EditText addField(LinearLayout form, String name, String hint, int inputType, String value) {
        TextView title = label(name, 14, TEXT);
        title.setPadding(0, dp(9), 0, dp(5));
        form.addView(title);
        EditText field = input(hint, inputType, value);
        field.setId(View.generateViewId());
        field.setSaveEnabled(false);
        title.setLabelFor(field.getId());
        if ((inputType & InputType.TYPE_MASK_VARIATION) != InputType.TYPE_TEXT_VARIATION_PASSWORD) {
            form.addView(field, new LinearLayout.LayoutParams(-1, dp(54)));
            return field;
        }
        // A password typed on a phone keyboard is easy to get wrong; let the person check it.
        ImageButton reveal = iconButton(R.drawable.ic_eye, "Mostrar contraseña", () -> {});
        reveal.setOnClickListener(v -> showPassword(field, reveal,
                field.getTransformationMethod() instanceof android.text.method.PasswordTransformationMethod));
        // Leaving the app masks it again, so the Recents thumbnail never shows the password.
        hidePassword = () -> showPassword(field, reveal, false);
        form.addView(clearableField(field, reveal, 54), new LinearLayout.LayoutParams(-1, dp(54)));
        return field;
    }

    private void showPassword(EditText field, ImageButton reveal, boolean visible) {
        int start = field.getSelectionStart(), end = field.getSelectionEnd();
        field.setTransformationMethod(visible ? null : android.text.method.PasswordTransformationMethod.getInstance());
        field.setSelection(start, end);
        updateIcon(reveal, visible ? R.drawable.ic_eye_off : R.drawable.ic_eye,
                visible ? "Ocultar contraseña" : "Mostrar contraseña");
        // While it is readable, the system keeps no screenshot of this screen for Recents.
        if (Build.VERSION.SDK_INT >= 33) setRecentsScreenshotEnabled(!visible);
    }

    private void testConnection(Navidrome account, String password, TextView button, TextView status) {
        connecting = true;
        button.setEnabled(false);
        status.setTextColor(MUTED);
        status.setText("Comprobando la conexión…");
        changes.execute(() -> {
            String problem = null;
            try {
                account.ping();
            } catch (Exception e) {
                problem = connectionError(e);
            }
            String failure = problem;
            main.post(() -> {
                if (isDestroyed()) return;
                if (failure != null) {
                    connectionFailed(button, status, failure);
                } else {
                    // The queue belongs to an account: keep it when the same account is saved again.
                    boolean sameAccount = api != null && api.identity.equals(account.identity);
                    if (!sameAccount) {
                        cancelQueuePreparation();
                        pendingPlayback = null;
                        if (controller != null) {
                            controller.stop();
                            controller.clearMediaItems();
                        }
                    }
                    persistConnection(account, password, button, status);
                }
            });
        });
    }

    private void persistConnection(Navidrome account, String password, TextView button, TextView status) {
        changes.execute(() -> {
            try {
                store.save(account, password);
            } catch (Exception e) {
                main.post(() -> {
                    if (!isDestroyed()) connectionFailed(button, status, "No se pudo guardar la conexión.");
                });
                return;
            }
            main.post(() -> {
                if (isDestroyed()) return;
                connecting = false;
                pendingPlayback = null;
                api = account;
                pages.evictAll();
                positions.evictAll();
                artwork.clear();
                changingFavorites.clear();
                favoriteTab = FavoriteTab.SONGS;
                recentLyrics.evictAll();
                savingPlaylistSongs.clear();
                savingQueuePlaylist = false;
                select(Section.ALBUMS);
                restorePlayerIfNeeded();
            });
        });
    }

    private void connectionFailed(TextView button, TextView status, String failure) {
        connecting = false;
        button.setEnabled(true);
        status.setTextColor(ERROR);
        status.setText(failure);
    }

    private void makePlayer() {
        playerPanel = column();
        playerPanel.setBackground(round(SURFACE, 16));
        playerPanel.setPadding(dp(7), dp(5), dp(4), dp(5));
        android.content.res.Configuration config = getResources().getConfiguration();
        compactPlayer = config.screenWidthDp < 360 || config.fontScale >= 1.3f;
        stackedPlayerHeader = false;
        playerHeader = line();
        trackSummary = line();
        trackSummary.setMinimumHeight(dp(48));
        trackSummary.setBackground(touch(SURFACE, 10));
        trackSummary.setFocusable(true);
        trackSummary.setAccessibilityDelegate(BUTTON_ACCESSIBILITY);
        trackSummary.setOnClickListener(v -> {
            expanded = !expanded;
            updatePlayer();
        });
        playerCover = artwork.new CoverView(this, ACCENT);
        playerCover.setBackground(round(BACKGROUND, 9));
        trackSummary.addView(playerCover, new LinearLayout.LayoutParams(dp(42), dp(42)));
        LinearLayout metadata = column();
        metadata.setGravity(Gravity.CENTER_VERTICAL);
        metadata.setPadding(dp(8), dp(4), dp(2), dp(4));
        metadata.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
        playerTitle = label("", 15, TEXT);
        playerTitle.setMaxLines(1);
        playerTitle.setEllipsize(TextUtils.TruncateAt.END);
        playerTitle.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        playerSubtitle = label("", 12, MUTED);
        playerSubtitle.setMaxLines(1);
        playerSubtitle.setEllipsize(TextUtils.TruncateAt.END);
        metadata.addView(playerTitle);
        metadata.addView(playerSubtitle);
        trackSummary.addView(metadata, new LinearLayout.LayoutParams(0, -2, 1));
        playerHeader.addView(trackSummary, new LinearLayout.LayoutParams(0, -2, 1));
        transport = line();
        transport.setGravity(Gravity.CENTER);
        playerPrevious = iconButton(R.drawable.ic_previous, "Ir al inicio o a la canción anterior", () -> skipTrack(false));
        transport.addView(playerPrevious, new LinearLayout.LayoutParams(dp(48), dp(48)));
        playToggle = iconButton(R.drawable.ic_play, "Reproducir", this::togglePlayback);
        playToggle.setBackground(touch(ACCENT, 24));
        playToggle.setImageTintList(ColorStateList.valueOf(BACKGROUND));
        transport.addView(playToggle, new LinearLayout.LayoutParams(dp(48), dp(48)));
        playerNext = iconButton(R.drawable.ic_next, "Siguiente canción", () -> skipTrack(true));
        transport.addView(playerNext, new LinearLayout.LayoutParams(dp(48), dp(48)));
        playerHeader.addView(transport, new LinearLayout.LayoutParams(-2, dp(48)));
        playerPanel.addView(playerHeader);

        seekPanel = column();
        seek = new SeekBar(this);
        seek.setMax(1_000);
        seek.setProgressTintList(ColorStateList.valueOf(ACCENT));
        seek.setThumbTintList(ColorStateList.valueOf(ACCENT));
        seek.setContentDescription("Posición de reproducción");
        seek.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onStartTrackingTouch(SeekBar bar) { dragging = true; }

            @Override public void onProgressChanged(SeekBar bar, int value, boolean fromUser) {
                long duration = knownDuration();
                if (!fromUser || duration <= 0) return;
                long position = duration * value / 1_000;
                if (dragging) {
                    showTimes(position, duration);
                } else {
                    controller.seekTo(position);
                }
            }

            @Override public void onStopTrackingTouch(SeekBar bar) {
                dragging = false;
                long duration = knownDuration();
                if (duration > 0) {
                    controller.seekTo(duration * bar.getProgress() / 1_000);
                }
            }
        });
        // A 48 dp touch band around the thin track, as for any other control.
        seekPanel.addView(seek, new LinearLayout.LayoutParams(-1, dp(48)));
        // Elapsed and total time sit under the ends of the track they describe.
        LinearLayout times = line();
        times.setPadding(seek.getPaddingLeft(), 0, seek.getPaddingRight(), 0);
        elapsed = label("", 13, MUTED);
        time = label("", 13, MUTED);
        time.setGravity(Gravity.END);
        times.addView(elapsed, new LinearLayout.LayoutParams(0, -2, 1));
        // While a sleep timer runs, its remaining minutes sit between the two times.
        sleepTimerRemaining = label("", 13, ACCENT);
        sleepTimerRemaining.setVisibility(View.GONE);
        times.addView(sleepTimerRemaining, new LinearLayout.LayoutParams(-2, -2));
        times.addView(time, new LinearLayout.LayoutParams(0, -2, 1));
        LinearLayout.LayoutParams timesPlacement = new LinearLayout.LayoutParams(-1, -2);
        timesPlacement.topMargin = -dp(10);
        seekPanel.addView(times, timesPlacement);
        displayedTimerMinutes = 0;
        LinearLayout controls = line();
        shuffleToggle = addPlaybackAction(controls, R.drawable.ic_shuffle, "Activar el modo aleatorio", () -> {
            if (controller != null) controller.setShuffleModeEnabled(!controller.getShuffleModeEnabled());
        });
        repeatToggle = addPlaybackAction(controls, R.drawable.ic_repeat, "Repetir", this::cycleRepeatMode);
        sleepTimerToggle = addPlaybackAction(controls, R.drawable.ic_timer, "Temporizador", this::showSleepTimer);
        for (ImageButton toggle : new ImageButton[] {shuffleToggle, repeatToggle, sleepTimerToggle}) {
            toggle.setImageTintList(PLAYBACK_MODE_TINT);
            // An active mode also gets a filled pill, so it does not rely on the icon colour alone.
            GradientDrawable pill = new GradientDrawable();
            pill.setCornerRadius(dp(12));
            pill.setColor(new ColorStateList(new int[][] {{android.R.attr.state_selected}, {}},
                    new int[] {SELECTED_FILL, Color.TRANSPARENT}));
            toggle.setBackground(new RippleDrawable(ColorStateList.valueOf(0x35B6D7C6), pill, round(Color.WHITE, 12)));
        }
        addPlaybackAction(controls, R.drawable.ic_queue, "Cola de reproducción", this::showQueue);
        addPlaybackAction(controls, R.drawable.ic_lyrics, "Letra de la canción", () -> showTrackDialog(true));
        addPlaybackAction(controls, R.drawable.ic_more, "Opciones de la canción actual", () -> showTrackDialog(false));
        seekPanel.addView(controls);
        playerPanel.addView(seekPanel);
        root.addView(playerPanel);
    }

    private ImageButton addPlaybackAction(LinearLayout controls, int icon, String title, Runnable action) {
        ImageButton view = iconButton(icon, title, action);
        LinearLayout.LayoutParams placement = new LinearLayout.LayoutParams(0, dp(48), 1);
        if (controls.getChildCount() != 0) placement.leftMargin = dp(4);
        controls.addView(view, placement);
        return view;
    }

    private void updatePlayerHeader(boolean expanded) {
        boolean stacked = compactPlayer && expanded;
        if (stackedPlayerHeader != stacked) {
            stackedPlayerHeader = stacked;
            playerHeader.setOrientation(stacked ? LinearLayout.VERTICAL : LinearLayout.HORIZONTAL);
            trackSummary.setLayoutParams(new LinearLayout.LayoutParams(stacked ? -1 : 0, -2, stacked ? 0 : 1));
            transport.setLayoutParams(new LinearLayout.LayoutParams(stacked ? -1 : -2, dp(48)));
        }
        int lines = expanded ? 2 : 1;
        if (playerTitle.getMaxLines() != lines) {
            playerTitle.setMaxLines(lines);
            playerSubtitle.setMaxLines(lines);
        }
        playerCover.setVisibility(!compactPlayer || expanded ? View.VISIBLE : View.GONE);
    }

    private void showTrackDialog(boolean lyrics) {
        MediaItem current = controller == null ? null : controller.getCurrentMediaItem();
        if (current == null || trackDialog != null) return;
        Uri uri = current.requestMetadata.mediaUri;
        if (uri == null || !api.identity.equals(uri.getAuthority())) return;
        LinearLayout content = column();
        content.setPadding(dp(24), dp(10), dp(24), dp(8));
        String title = TextUtils.isEmpty(current.mediaMetadata.title) ? "Canción actual"
                : current.mediaMetadata.title.toString();
        AlertDialog dialog = new AlertDialog.Builder(this).setTitle(lyrics ? "Letra · " + title : title).setView(content)
                .setNegativeButton("Cerrar", null).create();
        trackDialog = dialog;
        trackDialogLyrics = lyrics;
        dialog.setOnDismissListener(window -> {
            if (trackDialog != dialog) return;
            trackDialog = null;
            lyricsRows = null;
            cancelTrackLookup();
        });
        dialog.show();
        if (lyrics) {
            SongLyrics cached = recentLyrics.get(current.mediaId);
            if (cached != null) {
                showLyrics(content, cached);
            } else {
                loadTrackDetails(dialog, content, "Buscando letra…", account -> account.lyrics(current.mediaId), result -> {
                    if (!result.lines().isEmpty()) recentLyrics.put(current.mediaId, result);
                    showLyrics(content, result);
                });
            }
        } else {
            loadTrackDetails(dialog, content, "Consultando la canción…", account -> account.song(current.mediaId),
                    song -> showCurrentTrackActions(dialog, content, song));
        }
    }

    @FunctionalInterface
    private interface TrackDetails<T> {
        T load(Navidrome account) throws IOException;
    }

    private <T> void loadTrackDetails(AlertDialog dialog, LinearLayout content, String loading,
                                      TrackDetails<T> request, Consumer<T> render) {
        content.removeAllViews();
        TextView status = label(loading, 15, MUTED);
        status.setPadding(0, dp(10), 0, dp(10));
        status.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        content.addView(status);
        RequestCancellation scope = new RequestCancellation(disconnects);
        trackLookupCancellation = scope;
        Navidrome account = api.cancellable(scope);
        trackLookup = catalog.submit(() -> {
            try {
                T result = request.load(account);
                main.post(() -> {
                    if (trackDialog != dialog || !dialog.isShowing() || trackLookupCancellation != scope) return;
                    trackLookup = null;
                    trackLookupCancellation = null;
                    render.accept(result);
                });
            } catch (IOException failure) {
                main.post(() -> {
                    if (trackDialog != dialog || !dialog.isShowing() || trackLookupCancellation != scope) return;
                    trackLookup = null;
                    trackLookupCancellation = null;
                    status.setText(connectionError(failure));
                    addTrackAction(content, "Reintentar", () -> loadTrackDetails(dialog, content, loading, request, render));
                });
            }
        });
    }

    private void showLyrics(LinearLayout content, SongLyrics lyrics) {
        content.removeAllViews();
        if (lyrics.lines().isEmpty()) {
            content.addView(label("Navidrome no tiene letra para esta canción.", 15, MUTED));
            return;
        }
        ListView verses = new ListView(this);
        lyricsRows = new LyricsRows(lyrics, verses);
        verses.setAdapter(lyricsRows);
        if (lyrics.synced()) {
            Switch follow = new Switch(this);
            follow.setText("Seguir reproducción");
            follow.setMinHeight(dp(48));
            follow.setChecked(true);
            follow.setOnCheckedChangeListener((control, checked) -> {
                if (lyricsRows == null) return;
                lyricsRows.follow = checked;
                if (checked && controller != null) lyricsRows.sync(controller.getCurrentPosition());
            });
            content.addView(follow);
            verses.setOnItemClickListener((parent, view, position, id) -> {
                if (controller != null && controller.isCurrentMediaItemSeekable()) {
                    controller.seekTo(Math.max(0, lyrics.lines().get(position).startMs()));
                }
            });
            if (controller != null) lyricsRows.sync(controller.getCurrentPosition());
        }
        int height = Math.min(420, Math.max(130, getResources().getConfiguration().screenHeightDp / 2));
        content.addView(verses, new LinearLayout.LayoutParams(-1, dp(height)));
    }

    private final class LyricsRows extends BaseAdapter {
        private final SongLyrics lyrics;
        private final ListView verses;
        private int current = -1;
        private boolean follow = true;

        LyricsRows(SongLyrics lyrics, ListView verses) {
            this.lyrics = lyrics;
            this.verses = verses;
        }

        void sync(long position) {
            if (!lyrics.synced()) return;
            int line = lyrics.currentLine(position);
            if (line != current) {
                current = line;
                notifyDataSetChanged();
            }
            int visibleLine = Math.max(0, line);
            if (follow && (visibleLine < verses.getFirstVisiblePosition() || visibleLine > verses.getLastVisiblePosition())) {
                verses.setSelectionFromTop(Math.max(0, line - 1), 0);
            }
        }

        @Override public int getCount() { return lyrics.lines().size(); }
        @Override public SongLyrics.Line getItem(int position) { return lyrics.lines().get(position); }
        @Override public long getItemId(int position) { return position; }
        @Override public boolean hasStableIds() { return true; }
        @Override public boolean areAllItemsEnabled() { return lyrics.synced(); }
        @Override public boolean isEnabled(int position) { return lyrics.synced(); }

        @Override public View getView(int position, View recycled, ViewGroup parent) {
            TextView line = recycled == null ? label("", 17, TEXT) : (TextView) recycled;
            line.setPadding(0, dp(10), 0, dp(10));
            line.setMinHeight(dp(48));
            boolean active = position == current;
            line.setText(getItem(position).text());
            line.setTextColor(active ? ACCENT : TEXT);
            line.setTypeface(Typeface.DEFAULT, active ? Typeface.BOLD : Typeface.NORMAL);
            return line;
        }
    }

    private void showCurrentTrackActions(AlertDialog dialog, LinearLayout content, Navidrome.Item song) {
        content.removeAllViews();
        // Same plain rows as the long-press menu of a song, edge to edge like the platform list.
        content.setPadding(0, dp(2), 0, dp(8));
        addTrackMenuItem(content, song.starred ? "Quitar de favoritas" : "Añadir a favoritas", () -> {
            if (changingFavorites.contains(new FavoriteKey(song.kind, song.id))) {
                toast("Actualizando esta canción…");
                return;
            }
            dialog.dismiss();
            changeFavorite(song);
        });
        addTrackMenuItem(content, "Añadir a una lista", () -> {
            dialog.dismiss();
            openPlaylistPicker(song);
        });
        if (canOpenSongAlbum(song)) {
            addTrackMenuItem(content, "Ver álbum", () -> {
                dialog.dismiss();
                openSongAlbum(song);
            });
        }
        if (canOpenSongArtist(song)) {
            addTrackMenuItem(content, "Ver artista", () -> {
                dialog.dismiss();
                openSongArtist(song);
            });
        }
        if (canOpenSimilarSongs(song)) {
            addTrackMenuItem(content, Section.SIMILAR.label, () -> {
                dialog.dismiss();
                openSimilarSongs(song.artistId, song.artist);
            });
        }
    }

    private void addTrackMenuItem(LinearLayout content, String text, Runnable action) {
        TextView item = label(text, 18, TEXT);
        item.setGravity(Gravity.CENTER_VERTICAL);
        item.setMinHeight(dp(48));
        item.setPadding(dp(24), dp(12), dp(24), dp(12));
        item.setBackground(new RippleDrawable(ColorStateList.valueOf(0x35B6D7C6), null, new ColorDrawable(Color.WHITE)));
        item.setOnClickListener(view -> action.run());
        content.addView(item, new LinearLayout.LayoutParams(-1, -2));
    }

    private void addTrackAction(LinearLayout content, String label, Runnable action) {
        LinearLayout.LayoutParams placement = new LinearLayout.LayoutParams(-1, dp(48));
        if (content.getChildCount() != 0) placement.topMargin = dp(6);
        content.addView(button(label, false, action), placement);
    }

    private void cancelTrackLookup() {
        if (trackLookupCancellation != null) {
            trackLookupCancellation.cancel();
            trackLookupCancellation = null;
        }
        if (trackLookup != null) {
            trackLookup.cancel(true);
            if (trackLookup instanceof Runnable scheduled) catalog.remove(scheduled);
            trackLookup = null;
        }
    }

    private void showSleepTimer() {
        MediaController player = controller;
        if (player == null) return;
        long remaining = SleepTimer.remainingMinutes(sleepTimerDeadline(), SystemClock.elapsedRealtime());
        boolean endOfTrack = sleepAtEndOfTrack();
        // -1 stands for «at the end of this song»; the rest are minutes.
        int[] durations = {-1, 15, 30, 45, 60, 90};
        String[] options = {"Al terminar esta canción", "15 minutos", "30 minutos", "45 minutos", "1 hora", "1 hora y media"};
        AlertDialog.Builder dialog = new AlertDialog.Builder(this)
                .setTitle(endOfTrack ? "Temporizador · al terminar la canción"
                        : remaining == 0 ? "Temporizador" : "Temporizador · " + remaining + " min")
                .setItems(options, (window, selected) -> requestSleepTimer(player, durations[selected]))
                .setNegativeButton("Cerrar", null);
        if (remaining > 0 || endOfTrack) {
            dialog.setNeutralButton("Desactivar", (window, which) -> requestSleepTimer(player, 0));
        }
        dialog.show();
    }

    private void requestSleepTimer(MediaController player, int minutes) {
        if (controller != player) return;
        Bundle args = new Bundle();
        if (minutes < 0) args.putBoolean(PlaybackService.TIMER_END_OF_TRACK, true);
        else args.putInt(PlaybackService.TIMER_MINUTES, minutes);
        ListenableFuture<SessionResult> result = player.sendCustomCommand(PlaybackService.SET_SLEEP_TIMER, args);
        result.addListener(() -> {
            if (!started || controller != player) return;
            try {
                if (result.get().resultCode == SessionResult.RESULT_SUCCESS) return;
            } catch (Exception ignored) {
                // A disconnected session is reported like other command failures.
            }
            toast("No se pudo cambiar el temporizador.");
        }, command -> main.post(command));
    }

    private boolean sleepAtEndOfTrack() {
        return controller != null && controller.getSessionExtras().getBoolean(PlaybackService.TIMER_END_OF_TRACK);
    }

    private long sleepTimerDeadline() {
        return controller == null ? 0
                : controller.getSessionExtras().getLong(PlaybackService.TIMER_DEADLINE);
    }

    private void updateSleepTimer() {
        main.removeCallbacks(sleepTimerLabel);
        if (!started || !expanded || controller == null || playerPanel == null
                || controller.getCurrentMediaItem() == null) return;
        long deadline = sleepTimerDeadline();
        long now = SystemClock.elapsedRealtime();
        long minutes = SleepTimer.remainingMinutes(deadline, now);
        boolean endOfTrack = sleepAtEndOfTrack();
        // -1 marks the timer at the end of the song, so switching to or from it also redraws.
        long shown = endOfTrack ? -1 : minutes;
        if (shown != displayedTimerMinutes) {
            displayedTimerMinutes = shown;
            String remaining = endOfTrack ? "Al final de la canción" : minutes == 0 ? "" : minutes + " min";
            updateIcon(sleepTimerToggle, R.drawable.ic_timer, endOfTrack ? "Temporizador · al terminar la canción"
                    : minutes == 0 ? "Temporizador" : "Temporizador · " + minutes + " min");
            sleepTimerToggle.setSelected(shown != 0);
            sleepTimerRemaining.setText(remaining);
            sleepTimerRemaining.setVisibility(remaining.isEmpty() ? View.GONE : View.VISIBLE);
            sleepTimerRemaining.setContentDescription(endOfTrack ? "Se pausará al terminar la canción"
                    : minutes == 0 ? null : "El temporizador pausará en " + minutes + " min");
        }
        long delay = SleepTimer.untilMinuteChanges(deadline, now);
        if (delay > 0) main.postDelayed(sleepTimerLabel, delay);
    }

    /** One tap moves through off → this song → the whole queue → off, and says which mode is now on. */
    private void cycleRepeatMode() {
        MediaController player = controller;
        if (player == null) return;
        int next = switch (player.getRepeatMode()) {
            case Player.REPEAT_MODE_OFF -> Player.REPEAT_MODE_ONE;
            case Player.REPEAT_MODE_ONE -> Player.REPEAT_MODE_ALL;
            default -> Player.REPEAT_MODE_OFF;
        };
        player.setRepeatMode(next);
        repeatToggle.announceForAccessibility(switch (next) {
            case Player.REPEAT_MODE_ONE -> "Repetir la canción actual";
            case Player.REPEAT_MODE_ALL -> "Repetir toda la cola";
            default -> "Repetición desactivada";
        });
    }

    private void skipTrack(boolean forward) {
        MediaController player = controller;
        if (player == null) return;
        boolean failed = player.getPlayerError() != null;
        if (forward) {
            if (!player.hasNextMediaItem()) return;
            player.seekToNextMediaItem();
        } else {
            player.seekToPrevious();
        }
        if (failed) {
            player.prepare();
            player.play();
        }
    }

    private String playbackError(PlaybackException error) {
        if (error.getCause() instanceof HttpDataSource.InvalidResponseCodeException response
                && StreamRetry.serverBusy(response.responseCode)) {
            return "Navidrome está ocupado. Reintenta más tarde";
        }
        return switch (error.errorCode) {
            case PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED ->
                    network != null && network.getActiveNetwork() == null
                            ? "Sin conexión de red" : "No se puede conectar con Navidrome";
            case PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT,
                    PlaybackException.ERROR_CODE_TIMEOUT -> "El servidor tardó demasiado en responder";
            case PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS,
                    PlaybackException.ERROR_CODE_IO_INVALID_HTTP_CONTENT_TYPE -> "Navidrome no pudo enviar el audio";
            case PlaybackException.ERROR_CODE_IO_FILE_NOT_FOUND -> "La canción no está disponible";
            case PlaybackException.ERROR_CODE_IO_NO_PERMISSION -> "No hay permiso para reproducir esta canción";
            case PlaybackException.ERROR_CODE_PARSING_CONTAINER_UNSUPPORTED,
                    PlaybackException.ERROR_CODE_DECODING_FORMAT_UNSUPPORTED -> "Formato de audio incompatible";
            default -> "No se pudo reproducir esta canción";
        };
    }

    private void togglePlayback() {
        if (queuePreparation != null) {
            cancelQueuePreparation();
            updatePlayer();
            return;
        }
        if (controller == null) return;
        PlaybackException error = controller.getPlayerError();
        if (error != null && error.errorCode == PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED
                && network != null && network.getActiveNetwork() == null) {
            toast("Conecta el móvil a la red para reintentar.");
            return;
        }
        if (error != null || controller.getPlaybackState() == Player.STATE_IDLE) {
            controller.prepare();
            controller.play();
        } else if (controller.getPlaybackState() == Player.STATE_ENDED) {
            controller.seekToDefaultPosition(controller.getCurrentTimeline()
                    .getFirstWindowIndex(controller.getShuffleModeEnabled()));
            controller.play();
        } else if (controller.getPlayWhenReady()) {
            controller.pause();
        } else {
            controller.play();
        }
    }

    private void updatePlayer() {
        main.removeCallbacks(progress);
        if (playerPanel == null) return;
        MediaItem current = controller == null ? null : controller.getCurrentMediaItem();
        String playingId = current == null ? "" : current.mediaId;
        if (!playingId.equals(playingSongId)) {
            playingSongId = playingId;
            if (rows != null && !rows.tiles) rows.notifyDataSetChanged();
        }
        boolean preparing = queuePreparation != null;
        playerPanel.setVisibility(playerVisible() ? View.VISIBLE : View.GONE);
        if (current == null) {
            main.removeCallbacks(sleepTimerLabel);
            updatePlayerHeader(false);
            playerCover.bind(api, "", dp(42));
            if (preparing) {
                playerTitle.setText("Preparando la cola…");
                playerSubtitle.setText("");
                trackSummary.setContentDescription(playerTitle.getText());
                trackSummary.setEnabled(false);
                playerPrevious.setEnabled(false);
                updateIcon(playToggle, R.drawable.ic_close, "Cancelar la preparación de la cola");
                playToggle.setEnabled(true);
                playerNext.setEnabled(false);
                seekPanel.setVisibility(View.GONE);
            }
            return;
        }
        trackSummary.setEnabled(true);
        updatePlayerHeader(expanded);
        playToggle.setEnabled(true);
        Uri itemUri = current.requestMetadata.mediaUri;
        String cover = playerCover.getVisibility() == View.VISIBLE && itemUri != null
                && api.identity.equals(itemUri.getAuthority()) ? MusicTrack.artworkId(itemUri) : "";
        playerCover.bind(api, cover, dp(42));
        MediaMetadata metadata = controller.getMediaMetadata();
        PlaybackException error = controller.getPlayerError();
        CharSequence subtitle = preparing ? "Preparando la cola…"
                : error != null ? playbackError(error)
                : controller.getPlaybackState() == Player.STATE_BUFFERING ? "Cargando audio…"
                : TextUtils.isEmpty(metadata.artist) ? metadata.albumTitle : metadata.artist;
        if (!TextUtils.equals(playerTitle.getText(), metadata.title)) playerTitle.setText(metadata.title);
        if (!TextUtils.equals(playerSubtitle.getText(), subtitle)) playerSubtitle.setText(subtitle);
        String action = expanded ? "Contraer reproductor" : "Expandir reproductor";
        CharSequence trackDescription = TextUtils.isEmpty(metadata.title) ? action
                : TextUtils.isEmpty(subtitle) ? metadata.title + ". " + action
                : metadata.title + ". " + subtitle + ". " + action;
        if (!TextUtils.equals(trackSummary.getContentDescription(), trackDescription)) {
            trackSummary.setContentDescription(trackDescription);
        }
        boolean pause = controller.getPlayWhenReady() && error == null
                && controller.getPlaybackState() != Player.STATE_ENDED;
        if (preparing) {
            updateIcon(playToggle, R.drawable.ic_close, "Cancelar la preparación de la cola");
        } else {
            updateIcon(playToggle, error != null ? R.drawable.ic_refresh : pause ? R.drawable.ic_pause : R.drawable.ic_play,
                    error != null ? "Reintentar reproducción" : pause ? "Pausar" : "Reproducir");
        }
        playerPrevious.setEnabled(controller.isCommandAvailable(Player.COMMAND_SEEK_TO_PREVIOUS));
        playerNext.setEnabled(controller.hasNextMediaItem());
        boolean shuffled = controller.getShuffleModeEnabled();
        shuffleToggle.setSelected(shuffled);
        updateIcon(shuffleToggle, R.drawable.ic_shuffle,
                shuffled ? "Desactivar el modo aleatorio" : "Activar el modo aleatorio");
        int repeat = controller.getRepeatMode();
        repeatToggle.setSelected(repeat != Player.REPEAT_MODE_OFF);
        updateIcon(repeatToggle, repeat == Player.REPEAT_MODE_ONE ? R.drawable.ic_repeat_one : R.drawable.ic_repeat,
                switch (repeat) {
            case Player.REPEAT_MODE_ONE -> "Repetir la canción actual. Cambiar modo.";
            case Player.REPEAT_MODE_ALL -> "Repetir toda la cola. Cambiar modo.";
            default -> "Repetición desactivada. Cambiar modo.";
        });
        seekPanel.setVisibility(expanded ? View.VISIBLE : View.GONE);
        updateSleepTimer();
        // A queue reopened from disk is not loaded yet, but its saved length is enough to choose where to start.
        boolean loaded = controller.getPlaybackState() != Player.STATE_IDLE;
        seek.setEnabled(knownDuration() > 0 && (controller.isCurrentMediaItemSeekable() || !loaded));
        updateProgress();
    }

    private void showQueue() {
        MediaController player = controller;
        if (player == null || player.getMediaItemCount() == 0 || queueDialog != null) return;
        QueueRows adapter = new QueueRows(player);
        queueRows = adapter;
        // The two actions are icons beside the title, so the list keeps the room on every screen.
        LinearLayout title = adapter.header();
        title.setPaddingRelative(0, 0, 0, 0);
        LinearLayout header = column();
        header.setPaddingRelative(dp(24), dp(14), dp(12), dp(8));
        LinearLayout top = line();
        top.addView(title, new LinearLayout.LayoutParams(0, -2, 1));
        ImageButton current = iconButton(R.drawable.ic_current, "Ir a la canción actual", () -> {});
        top.addView(current, new LinearLayout.LayoutParams(dp(48), dp(48)));
        queueSaveButton = iconButton(R.drawable.ic_playlist_add, "Guardar la cola como lista",
                () -> showSaveQueuePlaylist(player));
        top.addView(queueSaveButton, new LinearLayout.LayoutParams(dp(48), dp(48)));
        header.addView(top, new LinearLayout.LayoutParams(-1, -2));
        // A removed track can be put back for a few seconds, in case the tap was a mistake.
        queueUndo = line();
        queueUndo.setVisibility(View.GONE);
        queueUndo.setPadding(0, dp(8), 0, 0);
        header.addView(queueUndo, new LinearLayout.LayoutParams(-1, -2));
        queueDialog = new AlertDialog.Builder(this)
                .setCustomTitle(header)
                .setAdapter(adapter, (dialog, position) -> {
                    if (controller != player || position >= adapter.getCount()) return;
                    int index = adapter.mediaIndex(position);
                    if (index != player.getCurrentMediaItemIndex() || player.getPlaybackState() == Player.STATE_ENDED) {
                        player.seekToDefaultPosition(index);
                    }
                    if (player.getPlaybackState() == Player.STATE_IDLE) player.prepare();
                    player.play();
                })
                .setNegativeButton("Cerrar", null)
                .create();
        queueDialog.setOnDismissListener(dialog -> {
            if (queueTrackDialog != null) queueTrackDialog.dismiss();
            queueTrackDialog = null;
            queueDialog = null;
            queueRows = null;
            queueSaveButton = null;
            queueUndo = null;
            main.removeCallbacks(hideQueueUndo);
        });
        queueDialog.show();
        setQueueSaveEnabled(!savingQueuePlaylist);
        ListView queueList = queueDialog.getListView();
        queueList.setFastScrollEnabled(adapter.getCount() > QUEUE_FAST_SCROLL_ROWS);
        showCurrentQueueRow(queueList, adapter);
        current.setOnClickListener(v -> showCurrentQueueRow(queueList, adapter));
        queueList.setOnItemLongClickListener((parent, view, position, id) ->
                showQueueActions(player, adapter, position));
        adapter.onMore = row -> showQueueActions(player, adapter, row);
    }

    private void removeQueuedTrack(MediaController player, int index, MediaItem item) {
        player.removeMediaItem(index);
        LinearLayout bar = queueUndo;
        if (bar == null) return;
        bar.removeAllViews();
        CharSequence title = item.mediaMetadata.title;
        TextView removed = oneLine("Quitada: " + (TextUtils.isEmpty(title) ? "canción" : title), 14, MUTED);
        bar.addView(removed, new LinearLayout.LayoutParams(0, -2, 1));
        bar.addView(button("Deshacer", false, () -> {
            main.removeCallbacks(hideQueueUndo);
            bar.setVisibility(View.INVISIBLE);
            if (controller == player) player.addMediaItem(Math.min(index, player.getMediaItemCount()), item);
        }), new LinearLayout.LayoutParams(-2, dp(48)));
        bar.setVisibility(View.VISIBLE);
        bar.announceForAccessibility(removed.getText() + ". Deshacer disponible");
        main.removeCallbacks(hideQueueUndo);
        main.postDelayed(hideQueueUndo, undoTimeout());
    }

    private void showCurrentQueueRow(ListView queueList, QueueRows adapter) {
        int current = adapter.currentRow();
        queueList.setSelectionFromTop(current, current > 0 ? dp(QUEUE_ROW_MIN_HEIGHT_DP) : 0);
    }

    private void showSaveQueuePlaylist(MediaController player) {
        if (savingQueuePlaylist || controller != player || queueTrackDialog != null) return;
        Timeline timeline = player.getCurrentTimeline();
        if (timeline.isEmpty()) return;
        boolean shuffled = player.getShuffleModeEnabled();
        Navidrome account = api;
        AlertDialog origin = queueDialog;
        queueTrackDialog = showPlaylistName("Guardar cola en Navidrome", songCount(timeline.getWindowCount()),
                title -> saveQueuePlaylist(account, origin, timeline, shuffled, title));
        queueTrackDialog.setOnDismissListener(dialog -> {
            if (queueTrackDialog == dialog) queueTrackDialog = null;
        });
    }

    private void saveQueuePlaylist(Navidrome account, AlertDialog origin, Timeline timeline, boolean shuffled, String title) {
        if (savingQueuePlaylist || account != api) return;
        savingQueuePlaylist = true;
        setQueueSaveEnabled(false);
        changes.execute(() -> {
            Navidrome.Result playlist;
            try {
                playlist = account.createPlaylist(title, queuedSongIds(timeline, shuffled, account.identity));
            } catch (IOException failure) {
                main.post(() -> {
                    if (finishSavingQueue(account)) toast(connectionError(failure));
                });
                return;
            }
            main.post(() -> {
                if (!finishSavingQueue(account)) return;
                pages.remove(new Destination(Section.PLAYLISTS, "", Section.PLAYLISTS.label));
                if (started && !setup && destination.section == Section.PLAYLISTS) refreshCurrentPage();
                if (started && queueDialog == origin && origin.isShowing()
                        && playlist.parent != null && !playlist.parent.id.isEmpty()) {
                    offerSavedPlaylist(origin, title, playlist, timeline.getWindowCount());
                } else {
                    toast("Lista creada: " + title);
                }
            });
        });
    }

    private boolean finishSavingQueue(Navidrome account) {
        if (isDestroyed() || account != api) return false;
        savingQueuePlaylist = false;
        setQueueSaveEnabled(true);
        return true;
    }

    private void offerSavedPlaylist(AlertDialog origin, String title, Navidrome.Result playlist, int submittedCount) {
        queueTrackDialog = new AlertDialog.Builder(this).setTitle("Lista guardada")
                .setMessage(title)
                .setPositiveButton("Abrir lista", (dialog, which) -> {
                    origin.dismiss();
                    if (playlist.items.size() == submittedCount) {
                        Destination target = new Destination(Section.PLAYLIST, playlist.parent.id, playlist.parent.name);
                        pages.put(target, new Page(playlist.parent, playlist.items, false, SystemClock.elapsedRealtime()));
                        history.push(destination);
                        navigate(target, true);
                    } else {
                        open(playlist.parent);
                    }
                })
                .setNegativeButton("Seguir escuchando", null)
                .setOnDismissListener(dialog -> {
                    if (queueTrackDialog == dialog) queueTrackDialog = null;
                })
                .show();
    }

    private void setQueueSaveEnabled(boolean enabled) {
        if (queueSaveButton != null) {
            queueSaveButton.setEnabled(enabled);
            updateIcon(queueSaveButton, R.drawable.ic_playlist_add,
                    enabled ? "Guardar la cola como lista" : "Guardando la cola como lista…");
        }
    }

    private static List<String> queuedSongIds(Timeline timeline, boolean shuffled, String account) throws IOException {
        ArrayList<String> ids = new ArrayList<>(timeline.getWindowCount());
        Timeline.Window window = new Timeline.Window();
        int index = timeline.getFirstWindowIndex(shuffled);
        while (index != C.INDEX_UNSET) {
            MediaItem item = timeline.getWindow(index, window).mediaItem;
            Uri uri = item.requestMetadata.mediaUri;
            if (uri == null || !account.equals(uri.getAuthority()) || item.mediaId.isEmpty()) {
                throw new Navidrome.ApiException("La cola contiene canciones de otra conexión.");
            }
            ids.add(item.mediaId);
            index = timeline.getNextWindowIndex(index, Player.REPEAT_MODE_OFF, shuffled);
        }
        return ids;
    }

    private boolean showQueueActions(MediaController player, QueueRows adapter, int row) {
        int index = adapter.mediaIndex(row);
        MediaItem item = adapter.getItem(row);
        int revision = adapter.orderRevision;
        Uri uri = item.requestMetadata.mediaUri;
        ArrayList<TrackAction> actions = new ArrayList<>();
        if (uri != null) {
            int last = adapter.getCount() - 1;
            if (index != player.getCurrentMediaItemIndex()) {
                actions.add(new TrackAction("Mover después de la canción actual",
                        () -> moveQueuedTrack(player, index, uri, QueueOrder.NEXT)));
            }
            if (row > 0) actions.add(new TrackAction("Subir", () -> moveQueuedTrack(player, index, uri, QueueOrder.UP)));
            if (row < last) {
                actions.add(new TrackAction("Bajar", () -> moveQueuedTrack(player, index, uri, QueueOrder.DOWN)));
                actions.add(new TrackAction("Mover al final", () -> moveQueuedTrack(player, index, uri, QueueOrder.LAST)));
            }
        }
        actions.add(new TrackAction("Quitar de la cola", () -> removeQueuedTrack(player, index, item)));
        if (uri != null && api.identity.equals(uri.getAuthority())) {
            AlertDialog origin = queueDialog;
            addSongNavigation(actions, new Navidrome.Item(MusicTrack.describe(item)), origin::dismiss);
        }
        queueTrackDialog = new AlertDialog.Builder(this).setTitle(item.mediaMetadata.title)
                .setItems(trackActionLabels(actions), (dialog, option) -> {
                    if (controller != player || queueRows != adapter || revision != adapter.orderRevision
                            || index >= player.getMediaItemCount() || !item.equals(player.getMediaItemAt(index))) {
                        toast("La cola ha cambiado. Vuelve a seleccionar la canción.");
                        return;
                    }
                    actions.get(option).invoke.run();
                })
                .setNegativeButton("Cerrar", null)
                .setOnDismissListener(dialog -> {
                    if (queueTrackDialog == dialog) queueTrackDialog = null;
                })
                .show();
        return true;
    }

    private void moveQueuedTrack(MediaController player, int index, Uri uri, int where) {
        ListenableFuture<SessionResult> result = player.sendCustomCommand(
                QueueCommand.MOVE, QueueCommand.move(index, uri.toString(), where));
        result.addListener(() -> {
            if (!started || isDestroyed() || controller != player) return;
            try {
                if (result.get().resultCode == SessionResult.RESULT_SUCCESS) {
                    String done = switch (where) {
                        case QueueOrder.NEXT -> "Colocada después de la canción actual";
                        case QueueOrder.LAST -> "Movida al final de la cola";
                        case QueueOrder.UP -> "Subida un puesto";
                        default -> "Bajada un puesto";
                    };
                    // The row moves in plain sight; only the bigger jumps also get a toast.
                    if (where == QueueOrder.NEXT || where == QueueOrder.LAST) toast(done);
                    else if (queueDialog != null) queueDialog.getListView().announceForAccessibility(done);
                    return;
                }
            } catch (Exception ignored) {
                // A disconnected session is reported like a rejected edit.
            }
            toast("No se pudo mover la canción en la cola.");
        }, command -> main.post(command));
    }

    private final class QueueRows extends BaseAdapter {
        private final Player player;
        private final NumberFormat numbers = NumberFormat.getIntegerInstance();
        private int[] shuffledIndices;
        private int orderRevision;
        private TextView status;
        java.util.function.IntConsumer onMore = row -> {};

        QueueRows(Player player) {
            this.player = player;
            updateOrder();
        }

        LinearLayout header() {
            LinearLayout header = column();
            header.setPaddingRelative(dp(24), dp(18), dp(24), dp(10));
            // Same title weight as the other dialogs.
            TextView title = label("Cola de reproducción", 20, TEXT);
            header.addView(title);
            status = label("", 13, MUTED);
            status.setPadding(0, dp(4), 0, 0);
            header.addView(status);
            updateStatus();
            return header;
        }

        void updateOrder() {
            orderRevision++;
            shuffledIndices = player.getShuffleModeEnabled()
                    ? MusicTrack.shuffledIndices(player.getCurrentTimeline()) : null;
            updateCurrent();
        }

        void updateCurrent() {
            updateStatus();
            notifyDataSetChanged();
        }

        private void updateStatus() {
            if (status == null || getCount() == 0) return;
            String mode = shuffledIndices == null ? "En orden" : "Aleatorio";
            String summary = "Canción " + numbers.format(currentRow() + 1) + " de " + numbers.format(getCount()) + "  ·  " + mode;
            if (!TextUtils.equals(status.getText(), summary)) status.setText(summary);
        }

        int currentRow() {
            int current = player.getCurrentMediaItemIndex();
            if (shuffledIndices == null) return Math.max(0, current);
            for (int row = 0; row < shuffledIndices.length; row++) {
                if (shuffledIndices[row] == current) return row;
            }
            return 0;
        }

        int mediaIndex(int row) { return shuffledIndices == null ? row : shuffledIndices[row]; }

        @Override public int getCount() {
            return shuffledIndices == null ? player.getMediaItemCount() : shuffledIndices.length;
        }

        @Override public MediaItem getItem(int position) { return player.getMediaItemAt(mediaIndex(position)); }
        @Override public long getItemId(int position) { return mediaIndex(position); }

        @Override public View getView(int position, View recycled, ViewGroup parent) {
            QueueRow row = recycled instanceof QueueRow existing ? existing : new QueueRow();
            MediaMetadata metadata = getItem(position).mediaMetadata;
            boolean current = mediaIndex(position) == player.getCurrentMediaItemIndex();
            row.bind(numbers.format(position + 1), metadata, current);
            row.more.setOnClickListener(v -> onMore.accept(position));
            // A long queue turns on fast scrolling, whose handle owns the last 48 dp of each row.
            row.setPaddingRelative(row.getPaddingStart(), row.getPaddingTop(),
                    dp(getCount() > QUEUE_FAST_SCROLL_ROWS ? 48 : 4), row.getPaddingBottom());
            return row;
        }
    }

    private final class QueueRow extends LinearLayout {
        private final TextView sequence;
        private final TextView title;
        private final TextView detail;
        final ImageButton more;

        QueueRow() {
            super(MainActivity.this);
            setGravity(Gravity.CENTER_VERTICAL);
            setMinimumHeight(dp(QUEUE_ROW_MIN_HEIGHT_DP));
            setPaddingRelative(dp(16), dp(5), dp(4), dp(5));
            sequence = label("", 13, MUTED);
            sequence.setGravity(Gravity.CENTER);
            sequence.setMinWidth(dp(40));
            sequence.setTypeface(Typeface.MONOSPACE);
            sequence.setPaddingRelative(dp(4), 0, dp(8), 0);
            addView(sequence, new LayoutParams(-2, -2));
            LinearLayout labels = column();
            title = oneLine("", 16, TEXT);
            detail = oneLine("", 13, MUTED);
            labels.addView(title);
            labels.addView(detail);
            addView(labels, new LayoutParams(0, -2, 1));
            more = iconButton(R.drawable.ic_more, "Más opciones", () -> {});
            more.setFocusable(false);
            addView(more, new LayoutParams(dp(48), dp(48)));
        }

        void bind(String index, MediaMetadata metadata, boolean current) {
            sequence.setText(index);
            sequence.setTextColor(current ? ACCENT : MUTED);
            title.setText(metadata.title);
            title.setTextColor(current ? ACCENT : TEXT);
            CharSequence artist = metadata.artist == null ? "" : metadata.artist;
            detail.setText(current ? (artist.length() == 0 ? "Canción actual" : "Canción actual  ·  " + artist) : artist);
            detail.setVisibility(detail.length() == 0 ? View.GONE : View.VISIBLE);
            updateIcon(more, R.drawable.ic_more, "Más opciones de " + metadata.title);
        }
    }

    private void updateProgress() {
        if (!started || !expanded || controller == null || playerPanel == null
                || controller.getCurrentMediaItem() == null) return;
        long duration = knownDuration();
        long position = controller.getCurrentPosition();
        if (lyricsRows != null && trackDialog != null && trackDialog.isShowing()) lyricsRows.sync(position);
        if (!dragging) {
            seek.setProgress(duration > 0 ? (int) (position * 1_000 / duration) : 0);
            showTimes(position, duration);
        }
        if (controller.isPlaying()) main.postDelayed(progress, 1_000);
    }

    /** The player's duration once the song is loaded, otherwise the length saved with it; 0 when unknown. */
    private long knownDuration() {
        if (controller == null) return 0;
        long loaded = controller.getDuration();
        if (loaded > 0) return loaded;
        MediaItem current = controller.getCurrentMediaItem();
        return current == null ? 0 : MusicTrack.seconds(current.mediaMetadata) * 1_000L;
    }

    private void showTimes(long position, long duration) {
        elapsed.setText(formatTime(position / 1_000));
        time.setText(duration > 0 ? formatTime(duration / 1_000) : "—");
        // A screen reader would otherwise announce the bar as a bare percentage.
        if (seek != null && Build.VERSION.SDK_INT >= 30) {
            seek.setStateDescription(formatTime(position / 1_000)
                    + (duration > 0 ? " de " + formatTime(duration / 1_000) : ""));
        }
    }

    private void showChromeForKeyboard() {
        if (navigationBar != null) navigationBar.setVisibility(keyboardShown ? View.GONE : View.VISIBLE);
        if (searchHeading != null) searchHeading.setVisibility(keyboardShown ? View.GONE : View.VISIBLE);
        if (playerPanel != null) playerPanel.setVisibility(playerVisible() ? View.VISIBLE : View.GONE);
    }

    private boolean playerVisible() {
        MediaItem current = controller == null ? null : controller.getCurrentMediaItem();
        return (current != null || queuePreparation != null) && !keyboardShown;
    }

    private void createRoot() {
        hidePassword = null;
        if (Build.VERSION.SDK_INT >= 33) setRecentsScreenshotEnabled(true);
        root = column();
        root.setBackgroundColor(BACKGROUND);
        root.setFocusableInTouchMode(true);
        // The root only holds focus so no field grabs it on its own; it is not a control worth highlighting.
        root.setDefaultFocusHighlightEnabled(false);
        root.setPadding(dp(16), 0, dp(16), 0);
        navigationBar = null;
        if (Build.VERSION.SDK_INT >= 30) {
            root.setOnApplyWindowInsetsListener((view, insets) -> {
                boolean keyboard = insets.isVisible(WindowInsets.Type.ime());
                if (keyboard != keyboardShown) {
                    keyboardShown = keyboard;
                    showChromeForKeyboard();
                }
                if (Build.VERSION.SDK_INT < 35) return view.onApplyWindowInsets(insets);
                android.graphics.Insets edges = insets.getInsets(
                        WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout());
                int bottom = Math.max(edges.bottom, insets.getInsets(WindowInsets.Type.ime()).bottom);
                view.setPadding(edges.left + dp(16), edges.top, edges.right + dp(16), bottom);
                return insets;
            });
        }
        setContentView(root);
        root.requestApplyInsets();
    }

    private void message(String text, boolean loading, Runnable retry) {
        LinearLayout box = column();
        box.setGravity(Gravity.CENTER);
        if (loading) {
            ProgressBar indicator = new ProgressBar(this);
            indicator.setIndeterminateTintList(ColorStateList.valueOf(ACCENT));
            box.addView(indicator, new LinearLayout.LayoutParams(dp(32), dp(32)));
        }
        TextView caption = label(text, 16, MUTED);
        caption.setGravity(Gravity.CENTER);
        caption.setPadding(dp(12), dp(12), dp(12), dp(12));
        // Loading and error messages replace the list, so the screen reader announces them.
        caption.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        box.addView(caption);
        if (retry != null) box.addView(button("Reintentar", false, retry), new LinearLayout.LayoutParams(-2, dp(48)));
        listArea.addView(box, new LinearLayout.LayoutParams(-1, 0, 1));
    }

    private final class Rows extends BaseAdapter implements SectionIndexer {
        List<Navidrome.Item> items;
        private final boolean tiles;
        private final ArtistIndex index;
        private final AlbumDiscs discs;

        Rows(List<Navidrome.Item> items, boolean tiles, ArtistIndex index, AlbumDiscs discs) {
            this.items = items;
            this.tiles = tiles;
            this.index = index;
            this.discs = discs;
        }

        @Override public Object[] getSections() { return index.sections(); }
        @Override public int getPositionForSection(int section) { return index.firstPosition(section); }
        @Override public int getSectionForPosition(int position) { return index.sectionAt(position); }
        @Override public int getCount() { return items.size() + discs.headerCount(); }
        @Override public Navidrome.Item getItem(int position) {
            int track = discs.trackIndex(position);
            return track >= 0 ? items.get(track) : null;
        }
        @Override public long getItemId(int position) { return position; }
        @Override public int getViewTypeCount() { return discs.headerCount() == 0 ? 1 : 2; }
        @Override public int getItemViewType(int position) { return discs.headerAt(position) == null ? 0 : 1; }

        @Override public View getView(int position, View recycled, ViewGroup parent) {
            AlbumDiscs.Disc disc = discs.headerAt(position);
            if (disc != null) {
                TextView heading = recycled == null ? makeDiscHeading() : (TextView) recycled;
                String title = "Disco " + disc.number() + "  ·  " + songCount(disc.end() - disc.start());
                heading.setText(title);
                heading.setContentDescription(title + ". Opciones de reproducción");
                return heading;
            }
            if (tiles) {
                AlbumTile tile = recycled == null ? new AlbumTile() : (AlbumTile) recycled;
                tile.bind(getItem(position));
                return tile;
            }
            Row row = recycled == null ? new Row() : (Row) recycled;
            row.bind(getItem(position), index.headingAt(position), position + 1);
            return row;
        }

        private TextView makeDiscHeading() {
            TextView heading = label("", 15, ACCENT);
            heading.setMinHeight(dp(48));
            heading.setGravity(Gravity.CENTER_VERTICAL | Gravity.START);
            heading.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
            heading.setPadding(dp(12), dp(6), dp(12), dp(6));
            heading.setCompoundDrawablePadding(dp(8));
            heading.setCompoundDrawablesRelativeWithIntrinsicBounds(0, 0, R.drawable.ic_play, 0);
            heading.setCompoundDrawableTintList(ColorStateList.valueOf(ACCENT));
            heading.setBackground(touch(SURFACE, 10));
            heading.setAccessibilityDelegate(BUTTON_ACCESSIBILITY);
            if (Build.VERSION.SDK_INT >= 28) heading.setAccessibilityHeading(true);
            return heading;
        }
    }

    private final class AlbumTile extends LinearLayout {
        private final AlbumArtwork.CoverView cover;
        private final TextView title, artist;
        private Navidrome.Item album;

        AlbumTile() {
            super(MainActivity.this);
            setOrientation(VERTICAL);
            cover = artwork.new CoverView(MainActivity.this, ACCENT);
            cover.setBackground(round(SURFACE, 16));
            addView(cover, new LayoutParams(-1, dp(132)));

            title = label("", 16, TEXT);
            title.setMaxLines(2);
            title.setEllipsize(TextUtils.TruncateAt.END);
            title.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
            title.setPadding(dp(2), dp(6), dp(2), 0);
            addView(title, new LayoutParams(-1, -2));
            artist = oneLine("", 13, MUTED);
            artist.setPadding(dp(2), dp(1), dp(2), 0);
            addView(artist, new LayoutParams(-1, -2));
        }

        void bind(Navidrome.Item item) {
            album = item;
            title.setText(item.name);
            boolean artistPage = destination.section == Section.ARTIST;
            artist.setText(artistPage ? (item.year > 0 ? Integer.toString(item.year) : "") : item.artist);
            artist.setVisibility(artist.length() == 0 ? View.INVISIBLE : View.VISIBLE);
            cover.bind(api, item.cover, Math.max(dp(132), getWidth()), !page.saved);
        }

        @Override protected void onMeasure(int widthSpec, int heightSpec) {
            int width = MeasureSpec.getSize(widthSpec);
            if (width > 0) cover.getLayoutParams().height = width;
            super.onMeasure(widthSpec, heightSpec);
            // GridView does not even out row heights: reserve the second title line below the artist
            // so a one-line tile is as tall as a two-line neighbour and the next row keeps its spacing.
            int missing = title.getMaxLines() - Math.max(1, title.getLineCount());
            if (missing > 0 && MeasureSpec.getMode(heightSpec) != MeasureSpec.EXACTLY) {
                setMeasuredDimension(getMeasuredWidth(), getMeasuredHeight() + missing * title.getLineHeight());
            }
        }

        @Override protected void onSizeChanged(int width, int height, int oldWidth, int oldHeight) {
            super.onSizeChanged(width, height, oldWidth, oldHeight);
            if (album != null && width > 0 && width != oldWidth && page != null) {
                cover.bind(api, album.cover, width, !page.saved);
            }
        }
    }

    private final class Row extends LinearLayout {
        final TextView tag, title, caption, trailing;
        final ImageButton favorite, more;
        final AlbumArtwork.CoverView cover;
        // With large text a one-line title leaves room for only a few letters beside the buttons.
        final boolean largeText = getResources().getConfiguration().fontScale >= 1.3f;
        Navidrome.Item item;

        Row() {
            super(MainActivity.this);
            setOrientation(HORIZONTAL);
            setGravity(Gravity.CENTER_VERTICAL);
            setMinimumHeight(dp(64));
            setPadding(0, dp(4), 0, dp(4));
            tag = oneLine("", 16, MUTED);
            tag.setGravity(Gravity.CENTER);
            addView(tag, new LayoutParams(dp(40), dp(48)));
            cover = artwork.new CoverView(MainActivity.this, ACCENT);
            cover.setBackground(round(SURFACE, 10));
            cover.setVisibility(View.GONE);
            addView(cover, new LayoutParams(dp(48), dp(48)));
            LinearLayout labels = column();
            labels.setPadding(dp(11), 0, dp(2), 0);
            title = oneLine("", 16, TEXT);
            caption = oneLine("", 13, MUTED);
            if (largeText) {
                title.setSingleLine(false);
                title.setMaxLines(2);
                // The caption gathers duration, plays and artist; one line would cut the artist off.
                caption.setSingleLine(false);
                caption.setMaxLines(2);
            }
            labels.addView(title);
            labels.addView(caption);
            addView(labels, new LayoutParams(0, -2, 1));
            trailing = label("", 12, MUTED);
            trailing.setGravity(Gravity.CENTER);
            // Keep a truncated title («…») visibly apart from the duration.
            trailing.setPaddingRelative(dp(8), 0, 0, 0);
            addView(trailing, new LayoutParams(-2, dp(42)));
            favorite = iconButton(R.drawable.ic_favorites, "Añadir a favoritas", () -> changeFavorite(item));
            favorite.setFocusable(false);
            addView(favorite, new LayoutParams(dp(48), dp(48)));
            // The same menu as a long press, for people who do not know the gesture.
            more = iconButton(R.drawable.ic_more, "Más opciones", () -> showTrackOptions(item));
            more.setFocusable(false);
            addView(more, new LayoutParams(dp(48), dp(48)));
        }

        void bind(Navidrome.Item data, String group, int place) {
            item = data;
            title.setText(data.name);
            boolean song = data.kind == Navidrome.Kind.SONG;
            boolean playlist = data.kind == Navidrome.Kind.PLAYLIST;
            boolean hasCover = data.kind == Navidrome.Kind.ALBUM || playlist && !data.cover.isEmpty();
            cover.bind(api, hasCover ? data.cover : "", dp(48), !page.saved);
            cover.setVisibility(hasCover ? View.VISIBLE : View.GONE);
            boolean indexedArtist = data.kind == Navidrome.Kind.ARTIST && destination.section == Section.ARTISTS
                    && page.artistIndex.sections().length != 0;
            tag.setVisibility(hasCover ? View.GONE : indexedArtist && group.isEmpty() ? View.INVISIBLE : View.VISIBLE);
            boolean playing = song && !data.id.isEmpty() && data.id.equals(playingSongId);
            title.setTextColor(playing ? ACCENT : TEXT);
            // Numbers and icons sit bare in the margin; only the playing song lights up.
            tag.setTextColor(playing ? ACCENT : MUTED);
            // A song shows its track number in an album and its place in the ranking; otherwise an icon.
            String number = !song ? "" : destination.section == Section.ALBUM && data.track > 0 ? String.valueOf(data.track)
                    : destination.section == Section.RANK ? String.valueOf(place) : "";
            // Songs, artists and playlists use the same vector icons as the app rather than text glyphs.
            int icon = data.kind == Navidrome.Kind.ARTIST && !indexedArtist ? R.drawable.ic_artists
                    : playlist ? R.drawable.ic_playlists
                    : song && number.isEmpty() || data.kind == Navidrome.Kind.GENRE ? R.drawable.ic_note : 0;
            if (icon != 0) {
                Drawable symbol = getDrawable(icon).mutate();
                symbol.setTint(playing ? ACCENT : MUTED);
                tag.setBackground(new InsetDrawable(symbol, dp(9), dp(13), dp(9), dp(13)));
            } else {
                tag.setBackground(null);
            }
            // Search over every type mixes artists, albums and songs, so each row names its type.
            boolean mixed = destination.section == Section.SEARCH && destination.filter() == SearchFilter.ALL;
            if (Build.VERSION.SDK_INT >= 30) setStateDescription(playing ? "Sonando ahora" : null);
            if (song) {
                boolean album = destination.section == Section.ALBUM;
                tag.setText(number);
                tag.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_AUTO);
                trailing.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_AUTO);
                // Inside an album the header already names its artist; only other artists (compilations) need a line.
                String description = album && page.parent != null && data.artist.equals(page.parent.artist) ? "" : data.artist;
                if (destination.section == Section.RANK) {
                    // The artist first: a long play count would push it out of the line.
                    String plays = data.plays + (data.plays == 1 ? " vez" : " veces");
                    description = description.isEmpty() ? plays : description + "  ·  " + plays;
                } else if (!album && !data.album.isEmpty()) {
                    description += (description.isEmpty() ? "" : "  ·  ") + data.album;
                }
                String duration = data.seconds > 0 ? formatTime(data.seconds) : "";
                // With large text the duration moves under the title so the title keeps the width.
                if (largeText && !duration.isEmpty()) {
                    // The ranking's own figure goes first, where the narrow line cannot cut it off.
                    if (destination.section == Section.RANK) {
                        String plays = data.plays + (data.plays == 1 ? " vez" : " veces");
                        description = plays + "  ·  " + duration + (data.artist.isEmpty() ? "" : "  ·  " + data.artist);
                    } else {
                        description = duration + (description.isEmpty() ? "" : "  ·  " + description);
                    }
                    duration = "";
                }
                caption.setText(description);
                // Mixed results show the type of the other rows; a song only needs it spoken.
                caption.setContentDescription(mixed ? "Canción. " + description : null);
                trailing.setText(duration);
                trailing.setTextSize(12);
            } else {
                boolean artist = data.kind == Navidrome.Kind.ARTIST;
                tag.setText(icon != 0 ? "" : artist ? group : "◉");
                // The index letter heads its group of artists, so it keeps the accent.
                if (artist) tag.setTextColor(ACCENT);
                String description = switch (data.kind) {
                    case ARTIST -> data.count == 1 ? "1 álbum" : data.count + " álbumes";
                    case PLAYLIST -> songCount(data.count) + (data.owner.isEmpty() ? "" : "  ·  " + data.owner);
                    case GENRE -> songCount(data.count);
                    // On an artist's page every album shares that artist, so show the year, as the grid does.
                    case ALBUM -> destination.section == Section.ARTIST
                            ? (data.year > 0 ? Integer.toString(data.year) : "") : data.artist;
                    default -> data.artist;
                };
                caption.setContentDescription(null);
                if (mixed) {
                    String type = artist ? "Artista" : data.kind == Navidrome.Kind.ALBUM ? "Álbum" : "";
                    if (!type.isEmpty()) description = type + (description.isEmpty() ? "" : "  ·  " + description);
                }
                caption.setText(description);
                // In the playlist picker a tap adds the song instead of opening the list.
                boolean adds = destination.section == Section.PLAYLIST_PICKER;
                trailing.setText(adds ? "+  " : "›  ");
                trailing.setTextSize(adds ? 22 : 12);
                // The arrow and the index letter are decoration: the screen reader skips them.
                trailing.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
                tag.setImportantForAccessibility(artist ? View.IMPORTANT_FOR_ACCESSIBILITY_NO
                        : View.IMPORTANT_FOR_ACCESSIBILITY_AUTO);
            }
            boolean showFavorite = song && destination.section != Section.HISTORY
                    || destination.section == Section.FAVORITES;
            favorite.setVisibility(showFavorite ? View.VISIBLE : View.GONE);
            if (showFavorite) bindFavorite(favorite, data);
            more.setVisibility(song ? View.VISIBLE : View.GONE);
            if (song) updateIcon(more, R.drawable.ic_more, "Más opciones de " + data.name);
            caption.setVisibility(caption.length() == 0 ? View.GONE : View.VISIBLE);
            trailing.setVisibility(trailing.length() == 0 ? View.GONE : View.VISIBLE);
        }
    }

    // The field spans the full width; its clear button sits inside the end of the field.
    private FrameLayout clearableField(EditText field, ImageButton clear, int height) {
        FrameLayout frame = new FrameLayout(this);
        field.setPaddingRelative(dp(12), 0, dp(48), 0);
        frame.addView(field, new FrameLayout.LayoutParams(-1, dp(height)));
        frame.addView(clear, new FrameLayout.LayoutParams(dp(48), dp(48), Gravity.END | Gravity.CENTER_VERTICAL));
        return frame;
    }

    private EditText input(String hint, int type, String value) {
        EditText field = new EditText(this);
        field.setInputType(type);
        // In landscape the keyboard would otherwise cover the app with its own full-screen editor.
        field.setImeOptions(EditorInfo.IME_FLAG_NO_EXTRACT_UI);
        field.setSingleLine(true);
        // setSingleLine replaces the transformation that hides passwords.
        if ((type & InputType.TYPE_MASK_VARIATION) == InputType.TYPE_TEXT_VARIATION_PASSWORD) {
            field.setTransformationMethod(android.text.method.PasswordTransformationMethod.getInstance());
            // Password inputs default to a monospace face; keep the form's typeface.
            field.setTypeface(Typeface.DEFAULT);
        }
        field.setTextSize(16);
        field.setTextColor(TEXT);
        field.setHintTextColor(MUTED);
        field.setHint(hint);
        field.setText(value);
        field.setPadding(dp(12), 0, dp(12), 0);
        field.setBackground(round(SURFACE, 10));
        return field;
    }

    private LinearLayout column() {
        LinearLayout layout = new LinearLayout(this);
        layout.setOrientation(LinearLayout.VERTICAL);
        return layout;
    }

    private LinearLayout line() {
        LinearLayout layout = new LinearLayout(this);
        layout.setGravity(Gravity.CENTER_VERTICAL);
        return layout;
    }

    private TextView label(CharSequence text, int size, int color) {
        TextView view = new TextView(this);
        view.setText(text);
        view.setTextSize(size);
        view.setTextColor(color);
        return view;
    }

    private TextView oneLine(String text, int size, int color) {
        TextView view = label(text, size, color);
        view.setSingleLine(true);
        view.setEllipsize(TextUtils.TruncateAt.END);
        return view;
    }

    private TextView button(String text, boolean primary, Runnable click) {
        TextView view = label(text, 14, primary ? BACKGROUND : TEXT);
        view.setTextColor(new ColorStateList(BUTTON_STATES, new int[] {DIMMED, ACCENT, primary ? BACKGROUND : TEXT}));
        view.setGravity(Gravity.CENTER);
        view.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        view.setPadding(dp(10), 0, dp(10), 0);
        view.setMinWidth(dp(48));
        // Large fonts wrap labels to two lines; buttons sized by their row may then grow past 48 dp.
        view.setMinHeight(dp(48));
        GradientDrawable fill = new GradientDrawable();
        fill.setCornerRadius(dp(9));
        fill.setColor(new ColorStateList(BUTTON_STATES, new int[] {SURFACE, SELECTED_FILL, primary ? ACCENT : SURFACE}));
        fill.setStroke(dp(1), new ColorStateList(BUTTON_STATES, new int[] {Color.TRANSPARENT, ACCENT, Color.TRANSPARENT}));
        view.setBackground(new RippleDrawable(ColorStateList.valueOf(0x35B6D7C6), fill, round(Color.WHITE, 9)));
        view.setOnClickListener(v -> click.run());
        view.setFocusable(true);
        view.setAccessibilityDelegate(BUTTON_ACCESSIBILITY);
        keepWordsWhole(view);
        return view;
    }

    /** A light choice among siblings (Canciones · Álbumes · Artistas): an outline, filled only when selected. */
    private TextView chip(String text, boolean selected, Runnable click) {
        TextView view = label(text, 14, TEXT);
        view.setTextColor(new ColorStateList(BUTTON_STATES, new int[] {DIMMED, ACCENT, TEXT}));
        view.setGravity(Gravity.CENTER);
        view.setSingleLine(true);
        // The outline is 36 dp tall, but the touch target keeps 48 dp.
        view.setMinHeight(dp(48));
        GradientDrawable fill = new GradientDrawable();
        fill.setCornerRadius(dp(18));
        fill.setColor(new ColorStateList(BUTTON_STATES, new int[] {Color.TRANSPARENT, SELECTED_FILL, Color.TRANSPARENT}));
        fill.setStroke(dp(1), new ColorStateList(BUTTON_STATES, new int[] {DIMMED, ACCENT, DIMMED}));
        RippleDrawable ripple = new RippleDrawable(ColorStateList.valueOf(0x35B6D7C6), fill, round(Color.WHITE, 18));
        view.setBackground(new android.graphics.drawable.InsetDrawable(ripple, 0, dp(6), 0, dp(6)));
        // After the background, which would otherwise replace the padding with its insets.
        view.setPadding(dp(14), 0, dp(14), 0);
        view.setSelected(selected);
        view.setOnClickListener(v -> click.run());
        view.setFocusable(true);
        view.setAccessibilityDelegate(BUTTON_ACCESSIBILITY);
        return view;
    }

    // Large text can make a row of chips wider than the screen; it scrolls sideways instead of clipping.
    private View chipScroll(LinearLayout chips) {
        android.widget.HorizontalScrollView scroll = new android.widget.HorizontalScrollView(this);
        scroll.setHorizontalScrollBarEnabled(false);
        scroll.addView(chips);
        return scroll;
    }

    /** A button whose icon says what it does and whose short label confirms it («▶ Reproducir»). */
    private TextView iconTextButton(int icon, String text, boolean primary, Runnable click) {
        TextView view = button(text, primary, click);
        android.graphics.drawable.Drawable symbol = getDrawable(icon).mutate();
        int size = dp(20);
        symbol.setBounds(0, 0, size, size);
        symbol.setTintList(new ColorStateList(BUTTON_STATES, new int[] {DIMMED, ACCENT, primary ? BACKGROUND : TEXT}));
        view.setCompoundDrawablesRelative(symbol, null, null, null);
        view.setCompoundDrawablePadding(dp(8));
        view.setPadding(dp(16), 0, dp(18), 0);
        return view;
    }

    // Large fonts can make a single word wider than its button; shrink it instead of breaking it mid-word.
    private void keepWordsWhole(TextView view) {
        float preferred = view.getTextSize();
        view.addOnLayoutChangeListener((v, left, top, right, bottom, oldLeft, oldTop, oldRight, oldBottom) -> {
            // A button sized by its own text cannot split a word; shrinking it would only narrow it further.
            android.view.ViewGroup.LayoutParams params = view.getLayoutParams();
            boolean weighted = params instanceof LinearLayout.LayoutParams line && line.weight > 0;
            if (params == null || params.width == android.view.ViewGroup.LayoutParams.WRAP_CONTENT && !weighted) return;
            int available = view.getWidth() - view.getTotalPaddingLeft() - view.getTotalPaddingRight();
            if (available <= 0) return;
            float chosen = wholeWordSize(view, available, preferred);
            if (Math.abs(view.getTextSize() - chosen) >= 1) view.post(() -> view.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, chosen));
        });
    }

    private float wholeWordSize(TextView view, int available, float preferred) {
        android.graphics.Paint paint = new android.graphics.Paint(view.getPaint());
        paint.setTextSize(preferred);
        float widest = 0;
        for (String word : view.getText().toString().split("\\s+")) widest = Math.max(widest, paint.measureText(word));
        // A small margin keeps the line breaker from splitting a word that only just fits.
        float fit = available * 0.95f;
        return widest > fit ? Math.max(dp(9), (float) Math.floor(preferred * fit / widest)) : preferred;
    }

    private ImageButton iconButton(int resource, String description, Runnable click) {
        ImageButton view = new ImageButton(this);
        view.setPadding(0, 0, 0, 0);
        view.setScaleType(ImageView.ScaleType.CENTER_INSIDE);
        view.setImageTintList(ICON_TINT);
        view.setBackground(touch(Color.TRANSPARENT, 12));
        view.setOnClickListener(v -> click.run());
        view.setFocusable(true);
        updateIcon(view, resource, description);
        return view;
    }

    /** An icon action that sits beside a primary button and needs to read as a button too. */
    private ImageButton roundIconButton(int resource, String description, Runnable click) {
        ImageButton view = iconButton(resource, description, click);
        view.setBackground(touch(SURFACE, 24));
        return view;
    }

    private static void updateIcon(ImageButton view, int resource, String description) {
        if (!(view.getTag() instanceof Integer current) || current != resource) {
            view.setImageResource(resource);
            view.setTag(resource);
        }
        if (!TextUtils.equals(view.getContentDescription(), description)) {
            view.setContentDescription(description);
            view.setTooltipText(description);
        }
    }

    private GradientDrawable round(int color, int radius) {
        GradientDrawable shape = new GradientDrawable();
        shape.setColor(color);
        shape.setCornerRadius(dp(radius));
        return shape;
    }

    private RippleDrawable touch(int color, int radius) {
        return new RippleDrawable(ColorStateList.valueOf(0x35B6D7C6),
                round(color, radius), round(Color.WHITE, radius));
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }

    private void toast(String message) {
        Toast.makeText(this, message, Toast.LENGTH_SHORT).show();
    }

    /** A playlist's length, written so that it does not read as a time of day: «1 h 5 min», «42 min». */
    private static String totalTime(long seconds) {
        long minutes = (seconds + 30) / 60;
        if (minutes < 1) return seconds + " s";
        if (minutes < 60) return minutes + " min";
        return minutes / 60 + " h" + (minutes % 60 == 0 ? "" : " " + minutes % 60 + " min");
    }

    private static String formatTime(long seconds) {
        long minutes = seconds / 60;
        String remainder = twoDigits(seconds % 60);
        if (minutes < 60) return minutes + ":" + remainder;
        return minutes / 60 + ":" + twoDigits(minutes % 60) + ":" + remainder;
    }

    private static String twoDigits(long value) {
        return value < 10 ? "0" + value : Long.toString(value);
    }

    private String connectionError(Exception failure) {
        if (failure instanceof java.io.IOException && network != null && network.getActiveNetwork() == null) {
            return "Sin conexión de red.";
        }
        if (failure instanceof java.net.UnknownHostException) return "No se encuentra la dirección del servidor.";
        if (failure instanceof java.net.SocketTimeoutException) return "El servidor tardó demasiado en responder.";
        if (failure instanceof javax.net.ssl.SSLException) return "No se pudo verificar la conexión HTTPS del servidor.";
        if (failure instanceof java.net.ConnectException) return "No se pudo conectar con Navidrome.";
        if (failure instanceof Navidrome.ApiException) return failure.getMessage();
        return "Error de conexión. Comprueba la URL y la red.";
    }
}
