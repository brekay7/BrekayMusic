@file:androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)

package id.brekay.music

import android.os.Looper
import androidx.media3.datasource.ByteArrayDataSource
import androidx.media3.datasource.DataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.session.MediaSession
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.*
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowMediaCodec
import java.io.IOException
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class VideoPreparationTest {
    private val app get() = ApplicationProvider.getApplicationContext<BrekayApp>()
    private val prefs get() = app.videoSync
    private val song = Song("Signal", "Lab", "", "recording", 180)
    private val clip = ClipSound("clip", "memory://clip.wav", 190_000)
    private val variants = listOf(VideoVariant(480, "memory://picture", clip = clip))
    private val key = "recording/clip"

    private suspend fun open(ticket: VideoPreparation.Ticket, check: suspend (ExoPlayer, VideoSession) -> Unit) {
        val playback = Playback()
        val audio = videoDecoder(app)
        audio.setMediaItem(song.mediaItem(), 23_000L)
        audio.play()
        playback.bind(audio)
        playback.showVideo()
        val frames = VideoHandoffTest.Frames(videoDecoder(app))
        val video = VideoSession(frames, DataSource.Factory { error("No second analysis") },
            23_000L, playback, prefs, song.key, ticket)
        try {
            video.load(ticket.variants(), 480)
            check(audio, video)
            assertTrue(audio.playWhenReady)
            assertEquals(0f, frames.volume, .001f)
        } finally {
            video.release()
            playback.unbind()
            audio.release()
        }
    }

    @Test fun serviceStartsPreparationWithoutAnyPlayerScreen() {
        // An invalid remote ID and a local test signal keep the entire service test offline.
        val file = app.library.path(song)
        file.writeBytes(wave(bursts(0, 8000)))
        val service = Robolectric.buildService(MusicService::class.java).create()
        try {
            val session = service.get().onGetSession(MediaSession.ControllerInfo.createTestOnlyControllerInfo(
                app.packageName, 1, 1, 1, 1, true, android.os.Bundle.EMPTY))
            val player = session.player
            player.setMediaItem(song.mediaItem())
            player.prepare()
            player.play()
            val loop = shadowOf(Looper.getMainLooper())
            val end = System.nanoTime() + TimeUnit.SECONDS.toNanos(12)
            while (app.videoPreparation?.ticket(song, song.key) == null && System.nanoTime() < end) {
                loop.idleFor(20, TimeUnit.MILLISECONDS)
                Thread.sleep(5)
            }
            assertNotNull(app.videoPreparation?.ticket(song, song.key))
        } finally {
            service.destroy()
            file.delete()
        }
        assertNull(app.videoPreparation)
    }

    @Test fun firstVideoRequestStartsWithMeasuredOffsetAndReusesLookup() = runBlocking {
        ShadowMediaCodec.addDecoder("audio/raw", ShadowMediaCodec.CodecConfig(4096, 4096) { input, output ->
            output.put(input)
        })
        val wav = wave(bursts(-2480, 16000))
        val source = DataSource.Factory { ByteArrayDataSource(wav) }
        val trace = SoundTrace().apply { append(bursts(4000, 6000), 4_000_000L, 8000, 1) }
        val loads = AtomicInteger()
        val measurements = AtomicInteger()
        val prep = VideoPreparation(this, prefs, { loads.incrementAndGet(); variants }, { url, delta ->
            measurements.incrementAndGet()
            findIntro(url, source, delta) { trace }
        })
        prep.start(song, song.key, 180_000, false)
        val ticket = requireNotNull(prep.ticket(song, song.key))
        assertEquals(2480L, ticket.correction(clip))
        assertEquals(2480L, prefs.getLong(key, 0))
        prep.start(song, song.key, 180_000, false)
        assertSame(ticket, prep.ticket(song, song.key))
        repeat(2) {
            open(ticket) { audio, video ->
                assertTrue(video.matched)
                assertEquals(25_480L, video.player.currentPosition)
                assertEquals(23_000L, audio.currentPosition)
                video.align(clip) { error("No new match needed") }
            }
        }
        assertEquals(1, loads.get())
        assertEquals(1, measurements.get())
    }

    @Test fun openingDuringAnalysisDoesNotWaitOrRestartAudio() = runBlocking {
        val result = CompletableDeferred<Long>()
        val started = CompletableDeferred<Unit>()
        val prep = VideoPreparation(this, prefs, { variants }, { _, _ -> started.complete(Unit); result.await() })
        prep.start(song, song.key, 180_000, false)
        withTimeout(8000) {
            started.await()
            open(requireNotNull(prep.ticket(song, song.key))) { audio, video ->
                assertEquals(23_000L, video.player.currentPosition)
                val work = launch(start = CoroutineStart.UNDISPATCHED) {
                    video.align(clip) { error("Must join the running match") }
                }
                assertTrue(video.matching)
                audio.seekTo(28_000L)
                result.complete(3500L)
                work.join()
                assertEquals(31_500L, video.player.currentPosition)
                assertEquals(28_000L, audio.currentPosition)
            }
        }
    }

    @Test fun switchingTracksCancelsWorkAndRejectsLateResult() = runBlocking {
        val started = CompletableDeferred<Unit>()
        val prep = VideoPreparation(this, prefs, { variants }, { _, _ ->
            started.complete(Unit)
            try { awaitCancellation() } catch (_: CancellationException) { 4000L }
        })
        prep.start(song, song.key, 180_000, false)
        withTimeout(8000) { started.await() }
        val old = requireNotNull(prep.ticket(song, song.key))
        val next = song.copy(videoId = clip.id)
        prep.start(next, next.key, 190_000, false)
        assertNull(prep.ticket(song, song.key))
        assertNull(old.correction(clip))
        assertNull(requireNotNull(prep.ticket(next, next.key)).correction(clip))
        assertFalse(prefs.contains(key))
    }

    @Test fun manualCorrectionDuringAnalysisSurvivesCompletion() = runBlocking {
        val result = CompletableDeferred<Long>()
        val prep = VideoPreparation(this, prefs, { variants }, { _, _ -> result.await() })
        prep.start(song, song.key, 180_000, false)
        open(requireNotNull(prep.ticket(song, song.key))) { audio, video ->
            video.nudge(700)
            result.complete(2000)
            yield()
            assertEquals(700L, prefs.getLong(key, 0))
            assertTrue(prefs.getBoolean("manual/$key", false))
            assertEquals(23_700L, video.player.currentPosition)
            assertEquals(23_000L, audio.currentPosition)
        }
    }

    @Test fun respectsSavedOffsetsAndSkipsUnneededLookups() = runBlocking {
        val loads = AtomicInteger()
        val prep = VideoPreparation(this, prefs, { loads.incrementAndGet(); variants },
            { _, _ -> error("No measurement expected") })
        prep.start(song, song.key, 0, true)
        prep.start(song.copy(podcast = true), song.key, 0, false)
        prep.start(song.copy(localUri = "content://local"), song.key, 0, false)
        assertNull(prep.ticket(song, song.key))
        assertEquals(0, loads.get())
        prefs.edit().putLong(key, -220L).putBoolean("manual/$key", true).apply()
        prep.start(song, song.key, 0, false)
        val ticket = requireNotNull(prep.ticket(song, song.key))
        assertEquals(-220L, ticket.correction(clip))
        assertTrue(prefs.getBoolean("manual/$key", false))
        assertEquals(1, loads.get())
        assertNull(prep.ticket(song, "alternate"))
        prep.clear()
    }

    @Test fun aFailedLookupDoesNotBlockTheOnDemandPathAndUrlsExpire() = runBlocking {
        var time = 0L
        val prep = VideoPreparation(this, prefs, { throw IOException("offline") }, { _, _ -> null }, { time })
        prep.start(song, song.key, 0, false)
        val ticket = requireNotNull(prep.ticket(song, song.key))
        val fallback = ticket.variants().ifEmpty { loadVideoOptions(song) { variants } }
        assertEquals(variants, fallback)
        time += 15 * 60_000L
        assertNull(prep.ticket(song, song.key))
    }
}
