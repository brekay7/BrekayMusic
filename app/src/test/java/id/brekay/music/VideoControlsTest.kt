@file:androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)

package id.brekay.music

import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Row
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w320dp-h640dp-xhdpi")
class VideoControlsTest {
    @get:Rule val ui = createAndroidComposeRule<ComponentActivity>()
    private val app get() = ApplicationProvider.getApplicationContext<BrekayApp>()

    @Test fun doubleTapChangesSpeedWithoutAlsoSeeking() {
        val commands = mutableListOf<Pair<Int, Boolean>>()
        ui.setContent {
            Row {
                VideoJump(-1) { step, rate -> commands.add(step to rate) }
                VideoJump(1) { step, rate -> commands.add(step to rate) }
            }
        }
        ui.onNodeWithContentDescription("Mundur 10 detik").performTouchInput { doubleClick() }
        ui.onNodeWithContentDescription("Maju 10 detik").performTouchInput { doubleClick() }
        ui.onNodeWithContentDescription("Maju 10 detik").performClick()
        ui.mainClock.advanceTimeBy(700)
        ui.runOnIdle { assertEquals(listOf(-1 to true, 1 to true, 1 to false), commands) }
    }

    @Test fun failedVideoKeepsChannelAndRetryInsidePhonePlayer() {
        val song = Song("Wawancara", "Studio", "pop", videoId = "invalid", podcast = true)
        val playback = Playback()
        val engine = ui.runOnIdle { videoDecoder(app).also { playback.bind(it); playback.watch(listOf(song)) } }
        try {
            var channel: Song? = null
            ui.setContent { FullPlayer(playback, app.library, {}, {}, { channel = it }) }
            ui.waitUntil(12000) { ui.onAllNodesWithText("Coba lagi").fetchSemanticsNodes().isNotEmpty() }
            ui.onNodeWithText("Dengarkan").assertIsDisplayed()
            ui.onNodeWithContentDescription("Tutup pemutar").assertIsDisplayed()
            ui.onNodeWithText("Studio").performClick()
            ui.runOnIdle { assertEquals(song, channel); assertFalse(engine.playWhenReady) }
        } finally { ui.runOnIdle { playback.unbind(); engine.release() } }
    }

    @Test fun fullscreenKeepsTheSamePlayerAndOffersControlsInPlace() {
        val song = Song("Episode", "Studio", "pop", videoId = "invalid", podcast = true)
        val playback = Playback()
        val engine = ui.runOnIdle { videoDecoder(app).also { playback.bind(it); playback.watch(listOf(song)) } }
        val loading = java.util.concurrent.CountDownLatch(1)
        val requests = java.util.concurrent.atomic.AtomicInteger()
        val mini = androidx.compose.runtime.mutableStateOf(false)
        try {
            ui.setContent {
                CompositionLocalProvider(LocalPip provides mini.value) {
                    FullPlayer(playback, app.library, {}, {}, loadVideo = {
                        requests.incrementAndGet()
                        loading.await(60, java.util.concurrent.TimeUnit.SECONDS)
                        emptyList()
                    })
                }
            }
            ui.waitUntil(10000) { requests.get() > 0 }
            ui.onNodeWithText("Episode").assertIsDisplayed()
            ui.onNodeWithContentDescription("Posisi video").assertIsDisplayed()
            ui.onNodeWithContentDescription("Takarir otomatis").assertIsDisplayed().performClick()
            ui.onNodeWithContentDescription("Kecepatan video").assertDoesNotExist()
            ui.onNodeWithContentDescription("Setelan video").performClick()
            ui.onNodeWithContentDescription("Kecepatan video").performClick()
            ui.onNodeWithText("1.25×").performScrollTo().performClick()
            ui.onNodeWithContentDescription("Layar penuh").performClick()
            ui.onNodeWithText("Episode").assertDoesNotExist()
            ui.onNodeWithContentDescription("Keluar layar penuh").performClick()
            ui.onNodeWithText("Episode").assertIsDisplayed()
            ui.onNodeWithContentDescription("Setelan video").performClick()
            ui.onNodeWithText("1.25×").assertIsDisplayed()
            ui.onNodeWithContentDescription("Tutup setelan").performClick()
            ui.runOnIdle { mini.value = true }
            ui.onNodeWithText("Episode").assertDoesNotExist()
            ui.onNodeWithContentDescription("Setelan video").assertDoesNotExist()
            ui.onNodeWithContentDescription("Jeda video").assertDoesNotExist()
            ui.runOnIdle { mini.value = false }
            ui.onNodeWithText("Episode").assertIsDisplayed()
            ui.onNodeWithContentDescription("Layar penuh").assertIsDisplayed()
            ui.runOnIdle { assertEquals(1, requests.get()) }
        } finally {
            loading.countDown()
            ui.runOnIdle { playback.unbind(); engine.release() }
        }
    }

    @Test @Config(qualifiers = "w960dp-h540dp-land-mdpi")
    fun tvRetryIsFocusableAndKeepsTitle() {
        val song = Song("Episode", "Studio", "pop", videoId = "invalid", podcast = true)
        val playback = Playback()
        val engine = ui.runOnIdle { videoDecoder(app).also { playback.bind(it); playback.watch(listOf(song)) } }
        try {
            val actions = SongActions(app.library, playback) {}
            ui.setContent {
                CompositionLocalProvider(LocalTv provides true) {
                    TvPlayer(actions, PlayingArtwork(), {}, {}, loadVideo = { emptyList() })
                }
            }
            ui.waitUntil(12000) { ui.onAllNodesWithText("Coba lagi").fetchSemanticsNodes().isNotEmpty() }
            ui.onNodeWithText("Coba lagi").assertIsDisplayed()
            ui.onNodeWithText("Episode").assertIsDisplayed()
            ui.onNodeWithText("Studio").assertIsDisplayed()
            ui.onNodeWithText("Antrean").assertIsDisplayed()
            ui.onNodeWithText("Sampul").performClick()
            ui.onNodeWithContentDescription("Balik sampul untuk video").assertIsDisplayed().performClick()
            ui.onNodeWithText("Sampul").assertIsDisplayed()
        } finally { ui.runOnIdle { playback.unbind(); engine.release() } }
    }
}
