package id.brekay.music

import androidx.activity.ComponentActivity
import androidx.compose.runtime.*
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.schabi.newpipe.extractor.stream.StreamInfoItem
import org.schabi.newpipe.extractor.stream.StreamType

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w393dp-h850dp-port-xhdpi")
class ChannelTest {
    @get:Rule val ui = createAndroidComposeRule<ComponentActivity>()
    private val channel = "UC" + "a".repeat(22)
    private val seed = Song("Episode satu", "Studio", "", podcast = true, channelId = channel)
    private val next = PodcastEpisode(seed.copy(title="Episode dua", seconds=900), 1500, 0)

    @Test fun idSurvivesQueueAndRejectsDifferentChannel() {
        val item = StreamInfoItem(0,"https://www.youtube.com/watch?v=abc123def45",seed.title,StreamType.VIDEO_STREAM).apply {
            uploaderName = "Studio"
            uploaderUrl = "https://www.youtube.com/channel/$channel"
            duration = 600
        }
        val actual = requireNotNull(item.toEpisode()).song
        assertEquals(channel, Song.decode(actual.encode()).channelId)
        assertNull(item.toEpisode(1, "UC" + "b".repeat(22)))
        assertEquals("", channelFrom("https://youtube.com/channel/invalid"))
        assertEquals("", channelFrom(null))
    }

    @Test fun selectChannelThenWatchOrListen() {
        var opened = false
        var listened = false
        ui.setContent {
            var show by remember { mutableStateOf(false) }
            if (!show) ChannelLink(seed) { show = true }
            else PodcastChannel(seed, { show = false }, { opened = it == next.song },
                { songs,i -> listened = songs[i] == next.song }, { listOf(next) })
        }
        ui.onNodeWithText("Studio").performClick()
        ui.onNodeWithText("Video lain dari kanal ini").assertIsDisplayed()
        ui.waitUntil(16000) { ui.onAllNodesWithText("Episode dua").fetchSemanticsNodes().isNotEmpty() }
        ui.onNodeWithText("Tonton").performClick()
        ui.onNodeWithText("Dengarkan").performClick()
        ui.runOnIdle { assertTrue(opened && listened) }
        ui.onNodeWithContentDescription("Kembali").performClick()
        ui.onNodeWithText("Video lain dari kanal ini").assertDoesNotExist()
    }
}
