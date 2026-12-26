package id.brekay.music

import android.graphics.Bitmap
import android.view.KeyEvent
import androidx.activity.ComponentActivity
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.core.view.drawToBitmap
import androidx.media3.common.ForwardingPlayer
import androidx.media3.exoplayer.ExoPlayer
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

@OptIn(ExperimentalTestApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w960dp-h540dp-land-television-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class TvTest {
    @get:Rule val ui = createAndroidComposeRule<ComponentActivity>()
    private val app get() = ApplicationProvider.getApplicationContext<BrekayApp>()
    private val source = object : MusicSource {
        override fun searchPlaylists(query: String) = listOf(Playlist("P1", "Hindia dan teman", "Indie Jakarta", "indie"))
        override suspend fun playlistSongs(id: String) = mixes.first().songs
        override fun search(query: String) = mixes.first().songs.filter { it.artist.contains(query, true) }
        override fun audioStreams(song: Song) = error("No external streaming")
    }
    private fun capture(name: String) {
        val start = System.nanoTime()
        ui.waitUntil(4000) { System.nanoTime() - start > 420_000_000L }
        val image = ui.runOnIdle { ui.activity.findViewById<android.view.View>(android.R.id.content).drawToBitmap() }
        val dir = File("build/screens").apply { mkdirs() }
        File(dir, "TV$name.png").outputStream().use { image.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    private fun press(key: Key) {
        ui.onAllNodes(isFocused()).onLast().performKeyInput { pressKey(key) }
        ui.waitForIdle()
    }

    @Test fun remoteOpensSavesAndRevisitsDailyMix() {
        val lib = app.library
        lib.saveData(true)
        val playback = Playback()
        val search = SongSearch(source)
        ui.setContent { BrekayScreen(lib, playback, search, true) }
        ui.onNodeWithText("Daily Mix 6").assertIsDisplayed()
        capture("Home")
        ui.onNodeWithText("Putar").assertIsFocused()
        press(Key.DirectionDown)
        ui.onNodeWithText("Daily Mix 1").assertIsFocused()
        press(Key.DirectionRight)
        ui.onNodeWithText("Daily Mix 2").assertIsFocused()
        press(Key.DirectionCenter)
        ui.onNodeWithText("Putar semua").assertIsFocused()
        ui.onNodeWithText("Unduh semua").assertIsDisplayed()
        press(Key.DirectionRight)
        ui.onNodeWithText("Simpan").assertIsFocused()
        press(Key.DirectionCenter)
        ui.onNodeWithText("Tersimpan").assertIsDisplayed()
        capture("Playlist")
        ui.runOnIdle { assertEquals("mix:daily2", lib.shelf.lists.single().id) }
        ui.runOnIdle { ui.activity.onBackPressedDispatcher.onBackPressed() }
        ui.onNodeWithText("Daily Mix 2").assertIsFocused()
        ui.onNodeWithText("Daily Mix 6").assertIsDisplayed()
        ui.onNodeWithText("Koleksi").performClick()
        ui.onNodeWithText("Diperbarui setiap hari").assertIsDisplayed()
        ui.onNodeWithText("Daily Mix 2").performClick()
        ui.onNodeWithText("Tersimpan").assertIsDisplayed()
    }

    @Test fun searchPublicPlaylistsSettingsAndEq() {
        val lib = app.library
        lib.saveData(true)
        val playback = Playback()
        val search = SongSearch(source)
        ui.setContent { BrekayScreen(lib, playback, search, true) }
        ui.onNodeWithText("Cari").performClick()
        ui.onNode(hasSetTextAction()).performTextInput("Hindia")
        ui.waitUntil(12000) { !search.busy }
        ui.onNodeWithText("Hindia dan teman").assertIsDisplayed()
        ui.onNodeWithText("Evaluasi").assertIsDisplayed()
        capture("Search")
        ui.onNodeWithText("Hindia dan teman").performClick()
        ui.waitUntil(12000) { ui.onAllNodesWithText("Unduh semua").fetchSemanticsNodes().isNotEmpty() }
        ui.onNodeWithText("Simpan").performClick()
        ui.onNodeWithContentDescription("Pengaturan").performClick()
        ui.onNodeWithText("Equalizer").performClick()
        ui.onNodeWithContentDescription("Aktifkan equalizer").performClick()
        ui.runOnIdle { assertTrue(lib.eq.enabled) }
        capture("Equalizer")
        ui.onNodeWithContentDescription("Atur 60 Hz").performSemanticsAction(
            androidx.compose.ui.semantics.SemanticsActions.RequestFocus)
        press(Key.DirectionRight)
        ui.runOnIdle { assertEquals(1, lib.eq.levels.first()) }
        press(Key.DirectionDown)
        ui.onNodeWithContentDescription("Atur 150 Hz").assertIsFocused()
    }

    @Test
    @Config(sdk = [34], qualifiers = "w1280dp-h720dp-land-television-mdpi")
    fun tv720pStartsPlayerAndReturnsToBrowserWithRemote() {
        val lib = app.library
        lib.saveData(true)
        val playback = Playback()
        val search = SongSearch(source)
        val engine = ui.runOnIdle { ExoPlayer.Builder(app).setUsePlatformDiagnostics(false).build() }
        val player = object : ForwardingPlayer(engine) {
            override fun play() { engine.playWhenReady = true }
            override fun prepare() {}
        }
        ui.runOnIdle { playback.bind(player) }
        try {
            ui.setContent { BrekayScreen(lib, playback, search, true) }
            ui.onNodeWithText("Daily Mix 6").assertIsDisplayed()
            ui.onNodeWithText("Putar").assertIsFocused()
            press(Key.DirectionCenter)
            ui.onNodeWithContentDescription("Jeda").assertIsFocused()
            press(Key.MediaPlayPause)
            ui.runOnIdle { assertFalse(engine.playWhenReady) }
            press(Key.MediaPlayPause)
            ui.runOnIdle { assertTrue(engine.playWhenReady) }
            ui.runOnIdle { assertEquals(50, playback.queue.size) }
            press(Key.DirectionRight)
            ui.onNodeWithContentDescription("Berikutnya").assertIsFocused()
            press(Key.DirectionCenter)
            ui.runOnIdle { assertEquals(1, playback.index) }
            ui.runOnIdle { ui.activity.onBackPressedDispatcher.onBackPressed() }
            ui.onNodeWithText("Putar").assertIsFocused()
            ui.onNodeWithContentDescription("Buka pemutar").assertIsDisplayed()
            press(Key.MediaNext)
            ui.runOnIdle { assertEquals(2, playback.index) }
            press(Key.DirectionUp)
            ui.onNodeWithText("Beranda").assertIsFocused()
            press(Key.DirectionRight)
            ui.onNodeWithText("Cari").assertIsFocused()
            press(Key.DirectionCenter)
            ui.onNode(hasSetTextAction()).assertIsFocused()
            ui.onNodeWithText("Daily Mix 1").assertIsDisplayed()
            capture("Browse720")
        } finally { ui.runOnIdle { playback.unbind(); engine.release() } }
    }

    @Test fun playerRemoteSeekQueueLyricsAndMediaKeys() {
        val lib = app.library
        lib.saveData(true)
        val playback = Playback()
        val tracks = mixes.first().songs.take(10).map { it.copy(seconds = 235) }
        val engine = ui.runOnIdle {
            ExoPlayer.Builder(app).setUsePlatformDiagnostics(false).build().apply {
                setMediaItems(tracks.map(Song::mediaItem), 0, 48000L)
            }
        }
        val player = object : ForwardingPlayer(engine) {
            override fun play() {}
            override fun prepare() {}
        }
        ui.runOnIdle { playback.bind(player) }
        val actions = SongActions(lib, playback) {}
        try {
            ui.setContent {
                CompositionLocalProvider(LocalTv provides true) {
                    TvPlayer(actions, PlayingArtwork(), {}, {}) { _, _ ->
                        Lyrics((0..12).map { LyricLine(it * 10000L, "Baris lagu ${it + 1}") })
                    }
                }
            }
            capture("Player")
            ui.onNodeWithContentDescription("Lanjutkan").assertIsFocused()
            press(Key.DirectionUp)
            ui.onNodeWithContentDescription("Posisi putar, kiri atau kanan 10 detik").assertIsFocused()
            press(Key.DirectionRight)
            ui.runOnIdle { assertEquals(58000L, engine.currentPosition) }
            press(Key.DirectionDown)
            ui.onNodeWithText("Antrean").performClick()
            capture("Queue")
            ui.onNode(hasText("Evaluasi") and hasClickAction()).performSemanticsAction(
                androidx.compose.ui.semantics.SemanticsActions.RequestFocus)
            press(Key.DirectionRight)
            ui.onNodeWithContentDescription("Pindahkan Evaluasi").assertIsFocused()
            press(Key.DirectionCenter)
            ui.onNodeWithText("Pindah ke posisi 1 dari 10").assertIsFocused()
            press(Key.DirectionDown)
            press(Key.DirectionCenter)
            ui.runOnIdle {
                assertEquals(tracks[0], playback.queue[1])
                assertEquals(58000L, engine.currentPosition)
            }
            ui.onNodeWithContentDescription("Tutup antrean").performClick()
            ui.onNodeWithText("Lagu serupa").performClick()
            ui.onNodeWithContentDescription("Tutup rekomendasi").performClick()
            ui.onNodeWithText("Lirik").performClick()
            ui.onNodeWithText("Baris lagu 6").assertIsSelected()
            capture("Lyrics")
            ui.onNodeWithContentDescription("Tutup lirik").performClick()
            ui.runOnIdle {
                assertTrue(playback.handleMediaKey(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_MEDIA_NEXT)))
                assertTrue(playback.handleMediaKey(KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_MEDIA_NEXT)))
                assertFalse(playback.handleMediaKey(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_LEFT)))
            }
            ui.runOnIdle { assertEquals(2, playback.index) }
        } finally { ui.runOnIdle { playback.unbind(); engine.release() } }
    }
}
