@file:androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)

package id.brekay.music

import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.MimeTypes
import androidx.media3.common.Player
import androidx.media3.common.TrackGroup
import androidx.media3.common.Tracks
import androidx.media3.datasource.ByteArrayDataSource
import androidx.media3.datasource.DataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.exoplayer.source.MediaSource
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class VideoHandoffTest {
    private val app get() = ApplicationProvider.getApplicationContext<BrekayApp>()
    private val data = DataSource.Factory { ByteArrayDataSource(byteArrayOf(1, 2, 3)) }

    // Simulate a slow decoder, including the second first-frame callback after a seek.
    internal class Frames(base: ExoPlayer) : ExoPlayer by base {
        var time = 0L
        var ready = false
        override fun getPlaybackState() = if (ready) Player.STATE_READY else Player.STATE_BUFFERING
        override fun getCurrentPosition() = time
        override fun getDuration() = 180_000L
        override fun prepare() = Unit
        override fun setMediaSource(source: MediaSource, startPositionMs: Long) { time = startPositionMs }
        override fun seekTo(positionMs: Long) { time = positionMs }
        override fun getCurrentTracks() = Tracks(listOf(MimeTypes.VIDEO_H264, MimeTypes.AUDIO_AAC).map {
            Tracks.Group(TrackGroup(Format.Builder().setSampleMimeType(it).build()), false,
                intArrayOf(C.FORMAT_HANDLED), booleanArrayOf(true))
        })
    }

    private fun runSwitch(podcast: Boolean, test: (ExoPlayer, Playback, VideoSession, Frames) -> Unit) {
        val song = Song("Uji", "Studio", "pop", seconds = 180, podcast = podcast)
        val audio = ExoPlayer.Builder(app).setMediaSourceFactory(DefaultMediaSourceFactory(data))
            .setUsePlatformDiagnostics(false).build()
        val playback = Playback()
        audio.setMediaItems(listOf(song.mediaItem()), 0, 10_000L)
        audio.play()
        playback.bind(audio)
        playback.showVideo()
        val frames = Frames(videoDecoder(app))
        val video = VideoSession(frames, data, playback.position, playback)
        try {
            assertTrue(audio.playWhenReady)
            assertTrue(video.followingAudio)
            assertEquals(10_000L, playback.position)
            test(audio, playback, video, frames)
        } finally {
            video.release()
            playback.unbind()
            audio.release()
        }
    }

    @Test fun audioContinuesThroughLoadThenVideoAndBackgroundUseLatestPosition() {
        for (podcast in listOf(false, true)) runSwitch(podcast) { audio, playback, video, frames ->
            audio.seekTo(14_000)
            video.load(listOf(VideoVariant(360, "memory://local")), 360)
            assertEquals(14_000L, frames.time)
            assertTrue(audio.playWhenReady)
            assertFalse(frames.playWhenReady)
            video.onRenderedFirstFrame()
            assertTrue(audio.playWhenReady)
            audio.seekTo(16_000)
            frames.ready = true
            video.onRenderedFirstFrame()
            assertEquals(16_000L, frames.time)
            assertTrue(audio.playWhenReady)
            assertFalse(frames.playWhenReady)
            video.onRenderedFirstFrame()
            assertFalse(audio.playWhenReady)
            assertTrue(frames.playWhenReady)
            assertEquals(1f, frames.volume, 0f)
            assertFalse(video.followingAudio)
            frames.time = 58_900
            video.returnToAudio()
            assertNull(playback.videoKey)
            assertFalse(frames.playWhenReady)
            assertTrue(audio.playWhenReady)
            assertEquals(58_900L, audio.currentPosition)
            assertTrue(keepAudioRunning(audio))
            video.returnToAudio(false)
            assertTrue(audio.playWhenReady)
        }
    }

    @Test fun failedClipDoesNotStopTheSong() = runSwitch(false) { audio, playback, video, _ ->
        video.load(emptyList(), 360)
        assertTrue(video.error)
        assertTrue(audio.playWhenReady)
        audio.seekTo(31_000)
        video.returnToAudio()
        assertNull(playback.videoKey)
        assertTrue(audio.playWhenReady)
        assertEquals(31_000L, audio.currentPosition)
    }

    @Test fun pausingDuringLoadOrBeforeBackgroundNeverSurprisesTheListener() {
        for (loading in listOf(true, false)) runSwitch(true) { audio, playback, video, frames ->
            if (!loading) {
                frames.ready = true
                video.load(listOf(VideoVariant(360, "memory://local")), 360)
                video.onRenderedFirstFrame()
                assertTrue(frames.playWhenReady)
            }
            video.transport(false)
            assertFalse(frames.playWhenReady)
            assertFalse(audio.playWhenReady)
            video.returnToAudio()
            assertNull(playback.videoKey)
            assertFalse(audio.playWhenReady)
            assertFalse(keepAudioRunning(audio))
        }
    }

    @Test fun activeAndBufferingSessionsSurviveTaskDismissal() {
        val frames = Frames(videoDecoder(app))
        try {
            frames.play()
            assertTrue(keepAudioRunning(frames))
            frames.ready = true
            assertTrue(keepAudioRunning(frames))
            frames.pause()
            assertFalse(keepAudioRunning(frames))
        } finally { frames.release() }
    }
}
