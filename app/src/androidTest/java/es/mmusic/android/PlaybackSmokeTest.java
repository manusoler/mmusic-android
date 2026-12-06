package es.mmusic.android;

import android.content.ComponentName;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.drawable.BitmapDrawable;
import android.net.ConnectivityManager;
import android.os.Build;
import android.os.Bundle;
import android.os.ParcelFileDescriptor;
import android.os.SystemClock;
import android.text.TextUtils;
import android.view.View;
import android.view.ViewGroup;
import android.view.accessibility.AccessibilityNodeInfo;
import android.view.inspector.WindowInspector;
import android.view.inputmethod.EditorInfo;
import android.widget.AbsListView;
import android.widget.EditText;
import android.widget.ListView;
import android.widget.TextView;

import androidx.media3.common.MediaItem;
import androidx.media3.session.MediaController;
import androidx.media3.session.SessionToken;
import androidx.test.core.app.ActivityScenario;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;

import com.google.common.util.concurrent.ListenableFuture;

import org.junit.Test;
import org.junit.runner.RunWith;

import java.io.ByteArrayOutputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Predicate;

import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

@RunWith(AndroidJUnit4.class)
public final class PlaybackSmokeTest {
    @Test public void browsesAlbumAndPlaysFavoritesOnShuffle() throws Exception {
        Context context = InstrumentationRegistry.getInstrumentation().getTargetContext();
        assertTrue("Use the isolated smoke build", context.getPackageName().endsWith(".smoke"));

        try (SmokeNavidrome server = new SmokeNavidrome()) {
            Navidrome account = new Navidrome(server.url(), SmokeNavidrome.USER, SmokeNavidrome.PASSWORD);
            account.ping();
            new ConnectionStore(context).save(account, SmokeNavidrome.PASSWORD);
            assertTrue(context.getSharedPreferences("library", Context.MODE_PRIVATE).edit().putBoolean("grid", true).commit());
            seedLargeCover(context, account);

            try (ActivityScenario<MainActivity> app = ActivityScenario.launch(MainActivity.class)) {
                await(app, "album in the catalog", activity -> text(activity, SmokeNavidrome.ALBUM) != null);
                app.onActivity(activity -> click(described(activity, "Buscar")));
                await(app, "search field", activity -> searchField(activity) != null);
                app.onActivity(activity -> searchField(activity).setText("p"));
                app.onActivity(MainActivity::onBackPressed);
                await(app, "back to the catalog", activity -> text(activity, SmokeNavidrome.ALBUM) != null);
                app.onActivity(activity -> click(described(activity, "Buscar")));
                await(app, "blank search with no saved partial query", activity ->
                        text(activity, "Busca un artista, un álbum o una canción.") != null);
                app.onActivity(activity -> {
                    EditText query = searchField(activity);
                    query.setText(SmokeNavidrome.SEARCH_TERM);
                    query.onEditorAction(EditorInfo.IME_ACTION_SEARCH);
                });
                await(app, "search result", activity -> searchField(activity) != null
                        && text(activity, SmokeNavidrome.ALBUM) != null);
                app.onActivity(MainActivity::onBackPressed);
                app.onActivity(activity -> click(described(activity, "Buscar")));
                await(app, "recent search shortcut", activity -> text(activity, "Búsquedas recientes") != null);
                app.onActivity(activity -> click(text(activity, SmokeNavidrome.SEARCH_TERM)));
                await(app, "cached search result", activity -> text(activity, SmokeNavidrome.ALBUM) != null);
                assertEquals(1, server.searchRequests());
                app.onActivity(MainActivity::onBackPressed);
                app.onActivity(activity -> click(described(activity, "Buscar")));
                await(app, "clear search history action", activity -> described(activity, "Borrar búsquedas recientes") != null);
                app.onActivity(activity -> click(described(activity, "Borrar búsquedas recientes")));
                await(app, "search history cleared", activity -> text(activity, "Busca un artista, un álbum o una canción.") != null);
                app.onActivity(MainActivity::onBackPressed);
                app.onActivity(PlaybackSmokeTest::openFirstAlbum);
                await(app, "artist link in the album", activity -> described(activity, "Ver artista Artista de prueba") != null);
                app.onActivity(activity -> click(described(activity, "Ver artista Artista de prueba")));
                await(app, "artist album grid", activity -> text(activity, "2021") != null);
                app.onActivity(activity -> click(described(activity, "Ver álbumes en lista")));
                await(app, "artist albums in list mode", activity -> described(activity, "Ver álbumes en cuadrícula") != null
                        && text(activity, SmokeNavidrome.ALBUM) != null);
                await(app, "larger cached artwork in the compact list", activity ->
                        find(activity.getWindow().getDecorView(), view -> view.isShown()
                                && view instanceof AlbumArtwork.CoverView cover
                                && cover.getDrawable() instanceof BitmapDrawable bitmap
                                && bitmap.getBitmap().getPixel(0, 0) == Color.BLUE) != null);
                app.onActivity(activity -> click(described(activity, "Ver álbumes en cuadrícula")));
                await(app, "restored grid with album year", activity -> text(activity, "2021") != null);
                app.onActivity(PlaybackSmokeTest::openFirstAlbum);
                await(app, "track in the album", activity -> text(activity, SmokeNavidrome.FIRST) != null);
                app.onActivity(activity -> click(text(activity, "Reproducir")));

                AtomicReference<ListenableFuture<MediaController>> session = new AtomicReference<>();
                app.onActivity(activity -> session.set(new MediaController.Builder(activity,
                        new SessionToken(activity, new ComponentName(activity, PlaybackService.class))).buildAsync()));
                try {
                    MediaController player = session.get().get(15, TimeUnit.SECONDS);
                    await(app, "long server cooldown stops automatic retries", activity ->
                            player.getPlayerError() != null && described(activity, "Reintentar reproducción") != null);
                    await(app, "server is busy message", activity ->
                            text(activity, "Navidrome está ocupado. Reintenta más tarde") != null);
                    app.onActivity(activity -> click(described(activity, "Reintentar reproducción")));
                    await(app, "first album track playback", activity -> playing(player, SmokeNavidrome.FIRST_ID)
                            && !player.getShuffleModeEnabled() && player.getMediaItemCount() == SmokeNavidrome.ALBUM_TRACKS);
                    app.onActivity(activity -> assertEquals("track-extra-" + SmokeNavidrome.ALBUM_TRACKS,
                            player.getMediaItemAt(SmokeNavidrome.ALBUM_TRACKS - 1).mediaId));
                    assertTrue("The server asked for a two-second delay", server.shortWaitNanos() >= TimeUnit.SECONDS.toNanos(2));
                    verifyMeteredTransition(app, player, context, server);

                    app.onActivity(activity -> {
                        click(described(activity, "Aleatorio"));
                        click(described(activity, "Cancelar la preparación de la cola"));
                    });
                    InstrumentationRegistry.getInstrumentation().waitForIdleSync();
                    app.onActivity(activity -> {
                        assertTrue(!player.getShuffleModeEnabled() && playing(player, SmokeNavidrome.FIRST_ID));
                        assertEquals(SmokeNavidrome.ALBUM_TRACKS, player.getMediaItemCount());
                    });
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                        app.onActivity(activity -> {
                            expandPlayer(activity);
                            click(described(activity, "Cola de reproducción"));
                        });
                        await(app, "position in the full album queue", activity ->
                                dialogText("Canción 1 de 80  ·  En orden") != null);
                        interactWithDialog("Cerrar", AccessibilityNodeInfo.ACTION_CLICK, null);
                        app.onActivity(MainActivity::onBackPressed);
                    }

                    app.onActivity(activity -> click(find(activity.getWindow().getDecorView(), view ->
                            view.isShown() && view.isClickable()
                                    && TextUtils.equals(view.getContentDescription(), "Favoritas"))));
                    await(app, "favorites in the catalog", activity -> text(activity, SmokeNavidrome.FAVORITE) != null);
                    app.onActivity(activity -> click(described(activity, "Aleatorio")));
                    await(app, "shuffled favorites playback", activity ->
                            player.getShuffleModeEnabled() && player.getMediaItemCount() == 2
                                    && (playing(player, SmokeNavidrome.FAVORITE_ID)
                                    || playing(player, SmokeNavidrome.SECOND_ID))
                                    && (player.getMediaItemAt(0).mediaId.equals(SmokeNavidrome.FAVORITE_ID)
                                    || player.getMediaItemAt(1).mediaId.equals(SmokeNavidrome.FAVORITE_ID)));
                    AtomicReference<List<String>> expectedOrder = new AtomicReference<>();
                    AtomicReference<String> currentSongTitle = new AtomicReference<>();
                    app.onActivity(activity -> {
                        currentSongTitle.set(player.getMediaMetadata().title.toString());
                        ArrayList<String> order = new ArrayList<>();
                        for (int index : MusicTrack.shuffledIndices(player.getCurrentTimeline())) {
                            var track = MusicTrack.describe(player.getMediaItemAt(index));
                            assertEquals("album-one", track.albumId());
                            assertEquals("artist-one", track.artistId());
                            order.add(track.id());
                        }
                        expectedOrder.set(order);
                        expandPlayer(activity);
                        player.pause();
                    });
                    await(app, "paused playback and the timer control", activity ->
                            !player.isPlaying() && described(activity, "Temporizador") != null);
                    app.onActivity(activity -> {
                        Bundle timer = new Bundle();
                        timer.putInt(PlaybackService.TIMER_MINUTES, 15);
                        player.sendCustomCommand(PlaybackService.SET_SLEEP_TIMER, timer);
                    });
                    await(app, "active timer while paused", activity -> described(activity, "Temporizador · 15 min") != null);
                    app.onActivity(activity -> click(described(activity, "Temporizador · 15 min")));
                    interactWithDialog("Desactivar", AccessibilityNodeInfo.ACTION_CLICK, null);
                    await(app, "disabled timer", activity -> described(activity, "Temporizador") != null);
                    app.onActivity(activity -> click(described(activity, "Cola de reproducción")));
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                        await(app, "first shuffled row", activity -> dialogText("Canción 1 de 2  ·  Aleatorio") != null);
                        app.onActivity(activity -> player.seekToNextMediaItem());
                        await(app, "queue position updates after changing tracks", activity ->
                                dialogText("Canción 2 de 2  ·  Aleatorio") != null);
                        app.onActivity(activity -> player.seekToPreviousMediaItem());
                        await(app, "return to first shuffled row", activity ->
                                dialogText("Canción 1 de 2  ·  Aleatorio") != null);
                        selectDialogRow(app, currentSongTitle.get(), true);
                        selectDialogRow(app, "Ver álbum", false);
                        await(app, "album opened directly from the queue", activity -> text(activity, SmokeNavidrome.FIRST) != null);
                        // Opening another page collapses the player, so expand it again to reach the queue.
                        app.onActivity(PlaybackSmokeTest::expandPlayer);
                        app.onActivity(activity -> click(described(activity, "Cola de reproducción")));
                        selectDialogRow(app, currentSongTitle.get(), true);
                        selectDialogRow(app, "Ver artista", false);
                        await(app, "artist opened directly from the queue", activity -> text(activity, "2021") != null);
                        app.onActivity(PlaybackSmokeTest::expandPlayer);
                        app.onActivity(activity -> click(described(activity, "Cola de reproducción")));
                    }
                    interactWithDialog("Guardar la cola como lista", AccessibilityNodeInfo.ACTION_CLICK, null);
                    Bundle playlistName = new Bundle();
                    playlistName.putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, "Cola de prueba");
                    interactWithDialog("Nombre de la lista", AccessibilityNodeInfo.ACTION_SET_TEXT, playlistName);
                    interactWithDialog("Crear", AccessibilityNodeInfo.ACTION_CLICK, null);
                    interactWithDialog("Abrir lista", AccessibilityNodeInfo.ACTION_CLICK, null);
                    await(app, "the saved playlist and its tracks", activity ->
                            text(activity, "Cola de prueba") != null && text(activity, "Otra favorita") != null);
                    assertEquals(expectedOrder.get(), server.savedSongs());
                    app.onActivity(activity -> {
                        player.pause();
                        player.clearMediaItems();
                    });
                } finally {
                    app.onActivity(activity -> MediaController.releaseFuture(session.get()));
                }
            }
            server.makeFavoritesUnavailable();
            try (ActivityScenario<MainActivity> app = ActivityScenario.launch(MainActivity.class)) {
                await(app, "catalog after relaunch", activity -> text(activity, SmokeNavidrome.ALBUM) != null);
                app.onActivity(activity -> click(described(activity, "Favoritas")));
                await(app, "saved favorites after a failed server request", activity ->
                        text(activity, "Favoritas guardadas · Reintentar") != null
                                && text(activity, SmokeNavidrome.FAVORITE) != null);
                app.onActivity(activity -> click(text(activity, "Álbumes")));
                await(app, "saved favorite albums", activity -> text(activity, SmokeNavidrome.ALBUM) != null);
                app.onActivity(activity -> click(text(activity, "Artistas")));
                await(app, "saved favorite artists", activity -> text(activity, "Artista de prueba") != null);
                app.onActivity(activity -> click(described(activity, "Más oídas")));
                await(app, "fresh ranking from Navidrome", activity -> text(activity, "Canción del ranking") != null);
                assertEquals(2, server.rankingRequests());
            }
            server.makeRankingUnavailable();
            try (ActivityScenario<MainActivity> app = ActivityScenario.launch(MainActivity.class)) {
                await(app, "catalog after relaunch", activity -> text(activity, SmokeNavidrome.ALBUM) != null);
                app.onActivity(activity -> click(described(activity, "Más oídas")));
                await(app, "saved ranking without a new scan", activity ->
                        text(activity, "Clasificación guardada") != null && text(activity, "Canción del ranking") != null);
                assertEquals(2, server.rankingRequests());
                app.onActivity(activity -> click(described(activity, "Actualizar más oídas")));
                await(app, "saved ranking remains after failed refresh", activity ->
                        server.rankingRequests() == 3 && text(activity, "Clasificación guardada") != null
                                && text(activity, "Canción del ranking") != null);
            }
            LibraryPreviewStore previews = new LibraryPreviewStore(context.getNoBackupFilesDir().toPath());
            long now = System.currentTimeMillis();
            LibraryPreviewStore.Ranking ranking = previews.loadRanking(account.identity, now);
            assertNotNull(ranking);
            previews.saveRanking(account.identity, now - TimeUnit.HOURS.toMillis(6) - TimeUnit.MINUTES.toMillis(1),
                    ranking.items());
            try (ActivityScenario<MainActivity> app = ActivityScenario.launch(MainActivity.class)) {
                await(app, "catalog with an older saved ranking", activity -> text(activity, SmokeNavidrome.ALBUM) != null);
                app.onActivity(activity -> click(described(activity, "Más oídas")));
                await(app, "expired ranking refreshes automatically and stays visible", activity ->
                        server.rankingRequests() == 4 && text(activity, "Clasificación guardada") != null
                                && text(activity, "Canción del ranking") != null);
            }
        }
    }

    private static void verifyMeteredTransition(ActivityScenario<MainActivity> app, MediaController player,
                                                Context context, SmokeNavidrome server) throws Exception {
        String wifi = InstrumentationRegistry.getArguments().getString("mmusicMeteredNetwork");
        if (wifi == null || !wifi.matches("[a-zA-Z0-9._-]+")) return;
        ConnectivityManager network = context.getSystemService(ConnectivityManager.class);
        assertTrue("Start with an unmetered network on the test emulator", !network.isActiveNetworkMetered());
        assertEquals(0, server.firstTrackRate());
        DataUsage usage = new DataUsage(context);
        try {
            usage.setMeteredQuality(DataUsage.MeteredQuality.STANDARD);
            usage.setEnabled(true);
            app.onActivity(activity -> player.seekTo(4_000));
            await(app, "playback at the chosen position", activity ->
                    player.isPlaying() && player.getCurrentPosition() >= 4_000);
            setTestNetworkMetered(wifi, "true");
            await(app, "metered playback continues with the bitrate limit", activity ->
                    network.isActiveNetworkMetered() && server.firstTrackRate() == 128
                            && playing(player, SmokeNavidrome.FIRST_ID) && player.getCurrentPosition() >= 4_000
                            && player.getMediaItemCount() == SmokeNavidrome.ALBUM_TRACKS);
        } finally {
            setTestNetworkMetered(wifi, "undefined");
            usage.setEnabled(false);
        }
    }

    private static void setTestNetworkMetered(String wifi, String state) throws Exception {
        var automation = InstrumentationRegistry.getInstrumentation().getUiAutomation();
        try (var output = new ParcelFileDescriptor.AutoCloseInputStream(
                automation.executeShellCommand("cmd netpolicy set metered-network " + wifi + " " + state))) {
            while (output.read() != -1) {
                // Wait for the shell command to finish.
            }
        }
    }

    private static void seedLargeCover(Context context, Navidrome account) throws Exception {
        int size = ArtworkDiskCache.LARGE;
        Bitmap bitmap = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888);
        bitmap.eraseColor(Color.BLUE);
        ByteArrayOutputStream png = new ByteArrayOutputStream();
        assertTrue(bitmap.compress(Bitmap.CompressFormat.PNG, 100, png));
        bitmap.recycle();
        ArtworkDiskCache cache = new ArtworkDiskCache(context.getCacheDir().toPath().resolve("artwork"));
        cache.save(account.identity, SmokeNavidrome.COVER_ID, size, png.toByteArray(), System.currentTimeMillis());
    }

    private static boolean playing(MediaController player, String id) {
        MediaItem current = player.getCurrentMediaItem();
        return current != null && id.equals(current.mediaId) && player.isPlaying()
                && player.getCurrentPosition() >= 500;
    }

    private static void await(ActivityScenario<MainActivity> app, String label, Predicate<MainActivity> check) {
        long deadline = SystemClock.elapsedRealtime() + 15_000;
        AtomicBoolean ready = new AtomicBoolean();
        do {
            app.onActivity(activity -> ready.set(check.test(activity)));
            if (ready.get()) return;
            SystemClock.sleep(100);
        } while (SystemClock.elapsedRealtime() < deadline);
        fail("Timed out waiting for " + label);
    }

    private static void click(View view) {
        assertNotNull(view);
        assertTrue(view.isEnabled() && view.performClick());
    }

    private static void openFirstAlbum(MainActivity activity) {
        AbsListView albums = (AbsListView) find(activity.getWindow().getDecorView(),
                view -> view instanceof AbsListView && view.isShown());
        assertNotNull(albums);
        assertTrue(albums.performItemClick(albums.getChildAt(0), 0, albums.getItemIdAtPosition(0)));
    }

    private static View text(MainActivity activity, String value) {
        return find(activity.getWindow().getDecorView(), view -> view.isShown()
                && view instanceof TextView text && TextUtils.equals(text.getText(), value));
    }

    private static EditText searchField(MainActivity activity) {
        return (EditText) find(activity.getWindow().getDecorView(), view -> view.isShown()
                && view instanceof EditText edit && TextUtils.equals(edit.getHint(), "Artista, álbum o canción"));
    }

    private static View described(MainActivity activity, String value) {
        return find(activity.getWindow().getDecorView(), view -> view.isShown() && view.isClickable()
                && TextUtils.equals(view.getContentDescription(), value));
    }

    private static void expandPlayer(MainActivity activity) {
        click(find(activity.getWindow().getDecorView(), view -> view.isShown() && view.isClickable()
                && view.getContentDescription() != null
                && view.getContentDescription().toString().endsWith("Expandir reproductor")));
    }

    @androidx.annotation.RequiresApi(Build.VERSION_CODES.Q)
    private static View dialogText(String label) {
        for (View root : WindowInspector.getGlobalWindowViews()) {
            if (!root.hasWindowFocus()) continue;
            View text = find(root, view -> view.isShown() && view instanceof TextView value
                    && TextUtils.equals(value.getText(), label));
            if (text != null) return text;
        }
        return null;
    }

    private static void interactWithDialog(String label, int action, Bundle args) {
        var automation = InstrumentationRegistry.getInstrumentation().getUiAutomation();
        long deadline = SystemClock.elapsedRealtime() + 10_000;
        do {
            AccessibilityNodeInfo root = automation.getRootInActiveWindow();
            if (root != null && performDialogAction(root, label, action, args)) return;
            SystemClock.sleep(100);
        } while (SystemClock.elapsedRealtime() < deadline);
        fail("Timed out waiting for dialog action " + label);
    }

    private static boolean performDialogAction(AccessibilityNodeInfo node, String label, int action, Bundle args) {
        boolean matches = action == AccessibilityNodeInfo.ACTION_SET_TEXT ? node.isEditable()
                : label.equalsIgnoreCase(String.valueOf(node.getText()))
                        || label.equalsIgnoreCase(String.valueOf(node.getContentDescription()));
        if (matches && node.isVisibleToUser() && node.performAction(action, args)) return true;
        for (int i = 0; i < node.getChildCount(); i++) {
            AccessibilityNodeInfo child = node.getChild(i);
            if (child != null && performDialogAction(child, label, action, args)) return true;
        }
        return false;
    }

    @androidx.annotation.RequiresApi(Build.VERSION_CODES.Q)
    private static void selectDialogRow(ActivityScenario<MainActivity> app, String label, boolean longPress) {
        await(app, "dialog row " + label, activity -> {
            for (View root : WindowInspector.getGlobalWindowViews()) {
                if (!root.hasWindowFocus() || root == activity.getWindow().getDecorView()) continue;
                ListView list = (ListView) find(root, view -> view instanceof ListView && view.isShown());
                if (list == null || longPress && list.getOnItemLongClickListener() == null) continue;
                View text = find(list, view -> view.isShown() && view instanceof TextView value
                        && TextUtils.equals(value.getText(), label));
                if (text == null) continue;
                int position = list.getPositionForView(text);
                if (position == ListView.INVALID_POSITION) return false;
                View row = list.getChildAt(position - list.getFirstVisiblePosition());
                long id = list.getItemIdAtPosition(position);
                return longPress ? list.getOnItemLongClickListener().onItemLongClick(list, row, position, id)
                        : list.performItemClick(row, position, id);
            }
            return false;
        });
    }

    private static View find(View view, Predicate<View> match) {
        if (match.test(view)) return view;
        if (view instanceof ViewGroup group) {
            for (int i = 0; i < group.getChildCount(); i++) {
                View found = find(group.getChildAt(i), match);
                if (found != null) return found;
            }
        }
        return null;
    }
}
