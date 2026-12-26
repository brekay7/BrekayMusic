package id.brekay.music

import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Row
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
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

    @Test fun doubleTapChangesSpeedWithoutAlsoSeeking() {
        val commands = mutableListOf<String>()
        ui.setContent {
            Row {
                VideoJump(-1) { commands.add(it) }
                VideoJump(1) { commands.add(it) }
            }
        }
        ui.onNodeWithText("−10 dtk").performTouchInput { doubleClick() }
        ui.onNodeWithText("+10 dtk").performTouchInput { doubleClick() }
        ui.onNodeWithText("+10 dtk").performClick()
        // combinedClickable waits out the double-tap window before dispatching a single click.
        ui.mainClock.advanceTimeBy(700)
        ui.runOnIdle { assertEquals(listOf("rate(-1)", "rate(1)", "jump(10)"), commands) }
    }

    @Test fun malformedVideoIdFallsBackWithoutLoadingAWebView() {
        var closed = false
        val bad = Song("Tes", "Uji", "", videoId = "invalid")
        val playback = Playback()
        ui.setContent { VideoDialog(bad, playback) { closed = true } }
        ui.waitUntil(15000) { ui.onAllNodesWithText("Buka YouTube").fetchSemanticsNodes().isNotEmpty() }
        ui.onNodeWithText("Coba lagi").assertIsDisplayed()
        ui.onNodeWithContentDescription("Tutup video").performClick()
        ui.runOnIdle { assertTrue(closed) }
    }
}
