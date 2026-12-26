package id.brekay.music

import android.view.KeyEvent
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class VideoTest {
    @Test fun onlyValidIdsReachTheOfficialPlayer() {
        val html = embedPage("id.brekay.music", "abcd_e-fg12", 13400L)
        assertTrue(html.contains("https://www.youtube.com/iframe_api"))
        assertTrue(html.contains("start:13"))
        assertTrue(html.contains("controls:1"))
        assertTrue(html.contains("origin:'https://id.brekay.music'"))
        assertThrows(IllegalArgumentException::class.java) {
            embedPage("id.brekay.music", "';alert(1);", 0)
        }
        assertThrows(IllegalArgumentException::class.java) {
            embedPage("invalid'origin", "abcd_e-fg12", 0)
        }
    }

    @Test fun actualProviderStateDeterminesSpeedChoices() {
        val state = requireNotNull(VideoState.parse("""[0,1,51.5,1.25,[1,1.25],true,"hd720"]"""))
        assertTrue(state.playing)
        assertEquals("720p", state.quality)
        assertTrue(state.started)
        assertEquals(51.5, state.seconds, .001)
        assertEquals("1.25×", state.speed)
        assertTrue(state.allows(-1))
        assertFalse(state.allows(1))
        assertNull(VideoState.parse("null"))
        assertNull(VideoState.parse("bad"))
        assertEquals(150, VideoState.parse("[150]")?.error)
    }

    @Test fun tvArrowsNavigateUntilExpandedAndMediaKeysAlwaysWork() {
        assertNull(videoCommand(KeyEvent.KEYCODE_DPAD_RIGHT, true, false))
        assertNull(videoCommand(KeyEvent.KEYCODE_BACK, false, true))
        assertEquals("jump(10)", videoCommand(KeyEvent.KEYCODE_DPAD_RIGHT, false, true))
        assertEquals("rate(-1)", videoCommand(KeyEvent.KEYCODE_DPAD_DOWN, true, true))
        assertEquals("player.pauseVideo()", videoCommand(KeyEvent.KEYCODE_DPAD_CENTER, true, true))
        assertEquals("toggle()", videoCommand(KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE, false, false))
    }
}
