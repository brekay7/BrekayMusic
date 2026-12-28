@file:androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)

package id.brekay.music

import android.view.KeyEvent
import androidx.media3.common.Player
import androidx.media3.datasource.ByteArrayDataSource
import androidx.media3.datasource.DataSource
import androidx.media3.exoplayer.source.MergingMediaSource
import androidx.media3.exoplayer.source.ProgressiveMediaSource
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class VideoTest {
    private val app get() = ApplicationProvider.getApplicationContext<BrekayApp>()
    private val local = DataSource.Factory { ByteArrayDataSource(byteArrayOf(0, 1, 2, 3)) }
    private val sd = VideoVariant(360, "memory://sd")
    private val hd = VideoVariant(720, "memory://hd", "memory://sound")

    @Test fun malformedIdsAndUnsafeUrlsNeverLoad() {
        assertThrows(IllegalArgumentException::class.java) { videoVariants("bad-id") }
        assertFalse(streamUrl("https://example.com/stream"))
        assertFalse(streamUrl("https://notgooglevideo.com/media"))
        assertFalse(streamUrl("http://video.googlevideo.com/media"))
        assertTrue(streamUrl("https://video.googlevideo.com/media"))
    }

    @Test fun onlyCombineSeparateTracksAndPreferSuitableSize() {
        assertTrue(sd.mediaSource(local) is ProgressiveMediaSource)
        assertTrue(hd.mediaSource(local) is MergingMediaSource)
        assertTrue(hd.mediaSource(local, includeAudio = false) is ProgressiveMediaSource)
        assertEquals(sd, orderedVideo(listOf(hd, sd), 480).first())
        assertEquals(hd, orderedVideo(listOf(sd, hd), 720).first())
    }

    @Test fun fallbackAndFirstFrameGate() {
        val state = VideoSession(videoDecoder(app), local, 4500L)
        try {
            state.load(listOf(sd, hd), 720)
            assertEquals(hd, state.selected)
            assertEquals(0f, state.player.volume, .01f)
            state.unavailable()
            assertEquals(sd, state.selected)
            assertEquals(4500L, state.position)
            assertFalse(state.frame)
            state.onRenderedFirstFrame()
            assertEquals(1f, state.player.volume, .01f)
            assertTrue(state.frame)
            state.unavailable()
            assertTrue(state.error)
            assertFalse(state.frame)
            assertEquals(Player.STATE_IDLE, state.player.playbackState)
            state.rate(1)
            assertEquals(1.25f, state.speed, .001f)
        } finally { state.release() }
    }

    @Test fun watchesRightEpisodeBeforeBindingWithoutStartingAudio() {
        val playback = Playback()
        val second = Song("Dua", "Studio", "", "abcdefghijkl".take(11), 3000L, podcast = true)
        val first = second.copy(title = "Satu", videoId = "12345678901")
        playback.watch(listOf(first, second), 1)
        val player = videoDecoder(app)
        try {
            playback.bind(player)
            assertEquals(second, playback.song)
            assertEquals(second.key, playback.videoKey)
            assertFalse(player.playWhenReady)
            assertEquals(Player.STATE_IDLE, player.playbackState)
            playback.stopVideo()
            assertNull(playback.videoKey)
            playback.seek(1500)
            playback.showVideo()
            assertEquals(1500, playback.position)
            assertEquals(second.key, playback.videoKey)
            assertFalse(player.playWhenReady)
        } finally { playback.unbind(); player.release() }
    }

    @Test fun externalTrackChangeClearsThePreviousVideo() {
        val playback = Playback()
        val player = videoDecoder(app)
        try {
            player.setMediaItems(mixes.first().songs.take(2).map(Song::mediaItem))
            playback.bind(player)
            playback.showVideo()
            assertEquals(playback.song?.key, playback.videoKey)
            player.seekTo(1, 0)
            org.robolectric.Shadows.shadowOf(player.applicationLooper).idle()
            assertEquals(1, player.currentMediaItemIndex)
            assertEquals(1, playback.index)
            assertNull(playback.videoKey)
        } finally { playback.unbind(); player.release() }
    }

    @Test fun tvArrowsNavigateUntilExpandedAndMediaKeysAlwaysWork() {
        assertNull(videoCommand(KeyEvent.KEYCODE_DPAD_RIGHT, false))
        assertNull(videoCommand(KeyEvent.KEYCODE_BACK, true))
        assertEquals(VideoKey.FORWARD, videoCommand(KeyEvent.KEYCODE_DPAD_RIGHT, true))
        assertEquals(VideoKey.SLOWER, videoCommand(KeyEvent.KEYCODE_DPAD_DOWN, true))
        assertEquals(VideoKey.TOGGLE, videoCommand(KeyEvent.KEYCODE_DPAD_CENTER, true))
        assertEquals(VideoKey.TOGGLE, videoCommand(KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE, false))
    }

    @Test fun viralRanksFreshUploadsAboveOldClipsAndSupportsFiftyDistinctVideos() {
        val day = 86_400_000L
        val now = 50 * day
        val songs = List(52) { i ->
            val track = Song("Lagune $i", "Denny Caknan", "jawa", "v" + i.toString().padStart(10, '0'), 200)
            PodcastEpisode(track, 50_000L + i, now - (i + 1) * day / 2)
        }
        val stale = songs.first().copy(views = 99999999, published = now - 31 * day)
        val mix = jawaMix(listOf(stale) + songs + songs, 50, now)
        assertEquals("Jawa Viral", mix.name)
        assertTrue(jawaCandidate(songs.first().song))
        assertFalse(jawaCandidate(songs.first().song.copy(title = "Podcast caknan")))
        assertEquals(songs.take(50).map { it.song }, mix.songs)
        assertEquals(50, mix.songs.distinctBy { it.videoId }.size)
    }
}
