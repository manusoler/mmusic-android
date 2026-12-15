package es.mmusic.android;

import android.app.Instrumentation;
import android.content.ComponentName;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Color;
import android.net.Uri;

import androidx.media3.common.MediaItem;
import androidx.media3.common.MediaMetadata;
import androidx.media3.session.LibraryResult;
import androidx.media3.session.MediaBrowser;
import androidx.media3.session.MediaConstants;
import androidx.media3.session.SessionToken;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;

import com.google.common.collect.ImmutableList;
import com.google.common.util.concurrent.ListenableFuture;

import org.junit.Test;
import org.junit.runner.RunWith;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Supplier;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

/** The library as Android Auto browses it, and the covers it reads, against the local test server. */
@RunWith(AndroidJUnit4.class)
public final class LibraryBrowseSmokeTest {
    private final Instrumentation instrumentation = InstrumentationRegistry.getInstrumentation();

    @Test public void browsesTheLibraryAndPlaysFromWhereASongWasChosen() throws Exception {
        Context context = instrumentation.getTargetContext();
        assertTrue("Use the isolated smoke build", context.getPackageName().endsWith(".smoke"));

        try (SmokeNavidrome server = new SmokeNavidrome()) {
            Navidrome account = new Navidrome(server.url(), SmokeNavidrome.USER, SmokeNavidrome.PASSWORD);
            account.ping();
            new ConnectionStore(context).save(account, SmokeNavidrome.PASSWORD);

            ListenableFuture<MediaBrowser> connecting = onMain(() -> new MediaBrowser.Builder(context,
                    new SessionToken(context, new ComponentName(context, PlaybackService.class))).buildAsync());
            MediaBrowser browser = connecting.get(15, TimeUnit.SECONDS);
            try {
                LibraryResult<MediaItem> root = await(onMain(() -> browser.getLibraryRoot(null)));
                assertEquals("root result " + root.resultCode, LibraryResult.RESULT_SUCCESS, root.resultCode);
                assertEquals(LibraryIds.ROOT, root.value.mediaId);

                List<MediaItem> tabs = children(browser, LibraryIds.ROOT);
                assertEquals(List.of("Favoritas", "Álbumes", "Artistas", "Listas"), titles(tabs));

                List<MediaItem> recent = children(browser, LibraryIds.of(LibraryIds.ORDER, "RECENT"));
                assertEquals(SmokeNavidrome.ALBUM, recent.get(0).mediaMetadata.title.toString());
                assertTrue(recent.get(0).mediaMetadata.isBrowsable && recent.get(0).mediaMetadata.isPlayable);

                List<MediaItem> songs = children(browser, LibraryIds.of(LibraryIds.ALBUM, "album-one"));
                assertEquals(SmokeNavidrome.ALBUM_TRACKS, songs.size());
                assertEquals(LibraryIds.song(LibraryIds.ALBUM, "album-one", SmokeNavidrome.FIRST_ID), songs.get(0).mediaId);

                List<MediaItem> favorites = children(browser, LibraryIds.FAVORITES);
                assertEquals(4, favorites.size());
                assertEquals("Canciones", favorites.get(0).mediaMetadata.extras
                        .getString(MediaConstants.EXTRAS_KEY_CONTENT_STYLE_GROUP_TITLE));
                assertEquals(MediaMetadata.MEDIA_TYPE_ARTIST, (int) favorites.get(3).mediaMetadata.mediaType);

                List<MediaItem> page = await(onMain(() -> browser.getChildren(
                        LibraryIds.of(LibraryIds.ALBUM, "album-one"), 1, 30, null))).value;
                assertEquals(30, page.size());
                assertEquals("track-extra-31", page.get(0).mediaId.substring(page.get(0).mediaId.lastIndexOf('/') + 1));

                // A song chosen in the car brings the rest of its album, starting from it.
                MediaItem chosen = songs.get(1);
                onMain(() -> {
                    browser.setMediaItems(List.of(new MediaItem.Builder().setMediaId(chosen.mediaId).build()));
                    return null;
                });
                awaitCondition("album queue from the second song", () -> onMain(() ->
                        browser.getMediaItemCount() == SmokeNavidrome.ALBUM_TRACKS
                                && browser.getCurrentMediaItemIndex() == 1
                                && browser.getCurrentMediaItem() != null
                                && "track-two".equals(browser.getCurrentMediaItem().mediaId)));
                // Covers point at the app's provider, which car screens can read.
                List<MediaItem> artistAlbums = children(browser, LibraryIds.of(LibraryIds.ARTIST, "artist-one"));
                Uri artwork = artistAlbums.get(0).mediaMetadata.artworkUri;
                assertEquals(MusicTrack.artworkUri(account.identity, SmokeNavidrome.COVER_ID), artwork);

                // An id that is not part of the library is rejected.
                LibraryResult<ImmutableList<MediaItem>> foreign = await(onMain(() ->
                        browser.getChildren("album/../../x", 0, 10, null)));
                assertTrue(foreign.resultCode != LibraryResult.RESULT_SUCCESS);
            } finally {
                onMain(() -> {
                    browser.release();
                    return null;
                });
            }

            // The cover a car or headset asks for is served from the app's cache.
            seedCover(context, account);
            try (InputStream input = context.getContentResolver().openInputStream(
                    MusicTrack.artworkUri(account.identity, SmokeNavidrome.COVER_ID))) {
                assertNotNull(input);
                Bitmap cover = BitmapFactory.decodeStream(input);
                assertNotNull(cover);
                assertEquals(Color.RED, cover.getPixel(0, 0));
            }
        }
    }

    private static void seedCover(Context context, Navidrome account) throws Exception {
        Bitmap bitmap = Bitmap.createBitmap(ArtworkDiskCache.MEDIUM, ArtworkDiskCache.MEDIUM, Bitmap.Config.ARGB_8888);
        bitmap.eraseColor(Color.RED);
        ByteArrayOutputStream png = new ByteArrayOutputStream();
        assertTrue(bitmap.compress(Bitmap.CompressFormat.PNG, 100, png));
        new ArtworkDiskCache(context.getCacheDir().toPath().resolve("artwork")).save(account.identity,
                SmokeNavidrome.COVER_ID, ArtworkDiskCache.MEDIUM, png.toByteArray(), System.currentTimeMillis());
    }

    private List<MediaItem> children(MediaBrowser browser, String parent) throws Exception {
        LibraryResult<ImmutableList<MediaItem>> result = await(onMain(() ->
                browser.getChildren(parent, 0, Integer.MAX_VALUE, null)));
        assertEquals("children of " + parent, LibraryResult.RESULT_SUCCESS, result.resultCode);
        return result.value;
    }

    private static List<String> titles(List<MediaItem> items) {
        return items.stream().map(item -> item.mediaMetadata.title.toString()).toList();
    }

    private static <V> V await(ListenableFuture<V> future) throws Exception {
        return future.get(15, TimeUnit.SECONDS);
    }

    private void awaitCondition(String label, Supplier<Boolean> check) throws InterruptedException {
        long deadline = System.currentTimeMillis() + 15_000;
        while (!check.get()) {
            if (System.currentTimeMillis() > deadline) throw new AssertionError("Timed out: " + label);
            Thread.sleep(100);
        }
    }

    /** MediaBrowser is used on the thread it was built on: the main thread. */
    private <V> V onMain(Supplier<V> work) {
        AtomicReference<V> result = new AtomicReference<>();
        instrumentation.runOnMainSync(() -> result.set(work.get()));
        return result.get();
    }
}
