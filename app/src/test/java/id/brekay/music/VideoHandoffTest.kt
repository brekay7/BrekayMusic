@file:androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)

package id.brekay.music

import androidx.media3.common.C
import androidx.media3.common.FlagSet
import androidx.media3.common.Format
import androidx.media3.common.ForwardingPlayer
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
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.shadows.ShadowMediaCodec
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class VideoHandoffTest {
    private val app get() = ApplicationProvider.getApplicationContext<BrekayApp>()
    private val data = DataSource.Factory { ByteArrayDataSource(byteArrayOf(1, 2, 3)) }

    // A slow video decoder can deliver frames well after the sound has progressed.
    internal class Frames(base: ExoPlayer) : ExoPlayer by base {
        var time = 0L
        var ready = false
        override fun getPlaybackState() = if (ready) Player.STATE_READY else Player.STATE_BUFFERING
        override fun getCurrentPosition() = time
        override fun getDuration() = 180_000L
        override fun prepare() = Unit
        override fun setMediaSource(source: MediaSource, startPositionMs: Long) { time = startPositionMs }
        override fun seekTo(positionMs: Long) { time = positionMs }
        override fun getCurrentTracks() = Tracks(listOf(MimeTypes.VIDEO_H264, MimeTypes.AUDIO_AAC)
            .filterNot { it == MimeTypes.AUDIO_AAC && C.TRACK_TYPE_AUDIO in trackSelectionParameters.disabledTrackTypes }
            .map {
            Tracks.Group(TrackGroup(Format.Builder().setSampleMimeType(it).build()), false,
                intArrayOf(C.FORMAT_HANDLED), booleanArrayOf(true))
        })
    }

    private fun runSwitch(podcast: Boolean, clipData: DataSource.Factory = data,
        test: (ExoPlayer, Playback, VideoSession, Frames) -> Unit) {
        val song = Song("Uji", "Studio", "pop", seconds = 180, podcast = podcast)
        val audio = ExoPlayer.Builder(app).setMediaSourceFactory(DefaultMediaSourceFactory(data))
            .setUsePlatformDiagnostics(false).build()
        val playback = Playback()
        audio.setMediaItems(listOf(song.mediaItem()), 0, 10_000L)
        audio.play()
        // Advance the service clock explicitly, without playing media from the network.
        playback.bind(object : ForwardingPlayer(audio) {
            override fun getPlaybackState() = Player.STATE_READY
            override fun stop() = error("Switching modes must never stop the service")
            override fun prepare() = error("Switching modes must never restart audio")
            override fun pause() = error("Switching modes must never pause audio")
        })
        playback.showVideo()
        val frames = Frames(videoDecoder(app))
        val video = VideoSession(frames, clipData, playback.position, playback, app.getSharedPreferences("sync-test", 0))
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

    private fun ready(video: VideoSession, frames: Frames) {
        frames.ready = true
        video.onRenderedFirstFrame()
        video.onEvents(frames, Player.Events(FlagSet.Builder().add(Player.EVENT_PLAYBACK_STATE_CHANGED).build()))
        assertFalse(video.error)
    }

    @Test fun sameAudioSurvivesFirstFrameBufferingQualityAndReturnToCover() {
        for (podcast in listOf(false, true)) runSwitch(podcast) { audio, playback, video, frames ->
            val sd = VideoVariant(360, "memory://local")
            val hd = VideoVariant(720, "memory://hd", "memory://separate-audio")
            audio.seekTo(14_000)
            video.load(listOf(sd, hd), 360)
            assertEquals(14_000L, frames.time)
            assertTrue(audio.playWhenReady)
            assertTrue(C.TRACK_TYPE_AUDIO in frames.trackSelectionParameters.disabledTrackTypes)
            video.onRenderedFirstFrame()
            assertTrue(audio.playWhenReady)
            audio.seekTo(16_000)
            ready(video, frames)
            assertEquals(16_000L, frames.time)
            assertTrue(audio.playWhenReady)
            assertTrue(frames.playWhenReady)
            assertEquals(0f, frames.volume, 0f)
            assertTrue(video.followingAudio)

            frames.ready = false
            audio.seekTo(29_000)
            video.tick()
            assertEquals(29_000L, video.position)
            video.select(hd)
            assertEquals(29_000L, frames.time)
            assertTrue(audio.playWhenReady)
            ready(video, frames)
            assertEquals(0f, frames.volume, 0f)
            assertTrue(audio.playWhenReady)

            frames.time = 58_900
            audio.seekTo(59_000)
            video.returnToAudio()
            assertNull(playback.videoKey)
            assertFalse(frames.playWhenReady)
            assertTrue(audio.playWhenReady)
            assertEquals(59_000L, audio.currentPosition)
            video.returnToAudio(false)
            assertTrue(audio.playWhenReady)
        }
    }

    @Test fun sharedControlsAndMediaButtonsFollowTheService() = runSwitch(true) { audio, playback, video, frames ->
        video.load(listOf(VideoVariant(360, "memory://local")), 360)
        ready(video, frames)
        audio.pause()
        video.tick()
        assertFalse(frames.playWhenReady)
        assertFalse(video.requested)
        assertNotNull(playback.videoKey)
        audio.seekTo(30_000)
        video.tick()
        assertEquals(30_000L, frames.time)
        audio.play()
        video.tick()
        assertTrue(frames.playWhenReady)
        video.transport(false)
        assertFalse(audio.playWhenReady)
        assertFalse(frames.playWhenReady)
        video.transport(true)
        assertTrue(audio.playWhenReady)
        assertTrue(frames.playWhenReady)
        video.seek(52_000)
        assertEquals(52_000L, audio.currentPosition)
        assertEquals(52_000L, frames.time)
        video.rate(1)
        assertEquals(1.25f, audio.playbackParameters.speed, .001f)
        assertEquals(1.25f, frames.playbackParameters.speed, .001f)
        video.returnToAudio()
        assertEquals(1f, audio.playbackParameters.speed, .001f)
    }

    @Test fun smallDriftCorrectsOnlyTheImage() = runSwitch(false) { audio, _, video, frames ->
        video.load(listOf(VideoVariant(360, "memory://local")), 360)
        ready(video, frames)
        frames.time = 9_850
        video.tick()
        assertTrue(frames.playbackParameters.speed > 1f)
        assertEquals(9_850L, frames.time)
        frames.time = 10_150
        video.tick()
        assertTrue(frames.playbackParameters.speed < 1f)
        frames.time = 10_000
        video.tick()
        assertEquals(1f, frames.playbackParameters.speed, .001f)
        assertEquals(1f, audio.playbackParameters.speed, .001f)
        assertEquals(10_000L, audio.currentPosition)
        assertTrue(audio.playWhenReady)
    }

    @Test fun detectsDifferentIntroAndMovesOnlyThePicture() {
        // Robolectric supplies only 512 bytes by default, below one 100 ms WAV packet.
        ShadowMediaCodec.addDecoder("audio/raw", ShadowMediaCodec.CodecConfig(4096, 4096) { input, output ->
            output.put(input)
        })
        val wav = wave(bursts(-2480, 16000))
        val source = DataSource.Factory { ByteArrayDataSource(wav) }
        val trace = SoundTrace().apply { append(bursts(4000, 6000), 4_000_000L, 8000, 1) }
        val sound = ClipSound("clipA", "memory://track.wav", 190_000L)
        val sd = VideoVariant(360, "memory://sd", clip = sound)
        val hd = VideoVariant(720, "memory://hd", clip = sound)
        runSwitch(false, source) { audio, _, video, frames ->
            video.load(listOf(sd, hd), 360)
            ready(video, frames)
            runBlocking { video.align(sound) { trace } }
            assertTrue(video.matched)
            assertFalse(video.manual)
            assertEquals(2480L, video.offsetMs)
            assertEquals(12_480L, frames.time)
            assertEquals(10_000L, audio.currentPosition)
            assertEquals("CC", listOf(CaptionLine(12460, 12499, "CC")).lineAt(video.captionTime))
            video.select(hd)
            assertEquals(12_480L, frames.time)
            ready(video, frames)
            video.seek(20_000)
            assertEquals(22_480L, frames.time)
            assertEquals(20_000L, audio.currentPosition)
            video.returnToAudio()
            assertTrue(audio.playWhenReady)
            assertEquals(20_000L, audio.currentPosition)
        }
        runSwitch(false) { _, _, video, frames ->
            video.load(listOf(sd), 360)
            assertEquals(12_480L, frames.time)
            assertTrue(video.matched)
        }
    }

    @Test fun negativeOffsetWaitsForTheFirstFrameWithoutStoppingTheSong() = runSwitch(false) { audio, _, video, frames ->
        val clip = ClipSound("other", null, 170_000L)
        video.load(listOf(VideoVariant(360, "memory://video", clip = clip)), 360)
        ready(video, frames)
        video.nudge(-12_000)
        assertTrue(video.manual)
        assertEquals(0L, frames.time)
        assertFalse(frames.playWhenReady)
        assertTrue(audio.playWhenReady)
        audio.seekTo(12_000)
        video.tick()
        assertTrue(frames.playWhenReady)
        video.nudge(100)
        assertEquals(100L, frames.time)
        video.realign()
        assertFalse(video.manual)
        assertEquals(12_000L, frames.time)
        assertTrue(audio.playWhenReady)
    }

    @Test fun savedCorrectionDoesNotLeakIntoOtherUploadsOrTheOriginal() {
        fun option(id: String) = VideoVariant(480, "memory://video", clip = ClipSound(id, null, 180_000L))
        runSwitch(false) { _, _, video, _ ->
            video.load(listOf(option("alternate")), 480)
            video.nudge(1400)
        }
        runSwitch(false) { _, _, video, frames ->
            video.load(listOf(option("alternate")), 480)
            assertEquals(11_400L, frames.time)
            assertTrue(video.manual)
        }
        runSwitch(false) { _, playback, video, frames ->
            val same = option(requireNotNull(playback.song).key)
            video.load(listOf(option("different"), same), 480)
            assertEquals(10_000L, frames.time)
            video.select(same)
            assertFalse(video.canAlign)
            assertEquals(10_000L, frames.time)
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
