package id.brekay.music

import androidx.media3.common.C
import android.os.Looper
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.test.core.app.ApplicationProvider
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.robolectric.Shadows.shadowOf
import org.robolectric.shadows.ShadowAudioTrack
import java.io.ByteArrayOutputStream
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import androidx.media3.common.audio.AudioProcessingPipeline
import androidx.media3.common.audio.AudioProcessor
import com.google.common.collect.ImmutableList
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.nio.ByteBuffer
import java.nio.ByteOrder

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class PlaybackStartTest {
    @Test fun drainBeforeFirstSample() {
        val eq = MusicEqualizer { EqState() }
        val pipeline = AudioProcessingPipeline(ImmutableList.of<AudioProcessor>(eq))
        pipeline.configure(AudioProcessor.AudioFormat(44100, 2, C.ENCODING_PCM_16BIT))
        pipeline.flush()
        // DefaultAudioSink.processBuffers polls output before submitting the first PCM buffer.
        assertFalse(pipeline.output.hasRemaining())
    }

    @Test fun startupAndDrainWithFlatOrActiveEq() {
        for (preset in listOf(EqState(), EqState(true), EqState(true, presets.getValue("Rock")))) {
            for (channels in 1..2) {
                val eq = MusicEqualizer { preset }
                val pipeline = AudioProcessingPipeline(ImmutableList.of<AudioProcessor>(eq))
                pipeline.configure(AudioProcessor.AudioFormat(48000, channels, C.ENCODING_PCM_16BIT))
                repeat(2) {
                    pipeline.flush()
                    assertFalse(pipeline.output.hasRemaining())
                    pipeline.queueInput(AudioProcessor.EMPTY_BUFFER)
                    val samples = ByteBuffer.allocateDirect(1024 * channels * 2).order(ByteOrder.nativeOrder())
                    repeat(1024 * channels) { samples.putShort(1300) }
                    samples.flip()
                    pipeline.queueInput(samples)
                    val result = pipeline.output
                    assertEquals(1024 * channels * 2, result.remaining())
                    if (preset.name == "Datar") while (result.hasRemaining()) assertEquals(1300, result.short.toInt())
                    else result.position(result.limit())
                    pipeline.queueEndOfStream()
                    assertFalse(pipeline.output.hasRemaining())
                    assertTrue(pipeline.isEnded)
                }
                pipeline.reset()
            }
        }
    }

    @Test fun downloadPlaysWithoutAnyNetworkRequest() = checkOutput(true)
    @Test fun streamReachesAndroidAudioOutput() = checkOutput(false)

    private fun checkOutput(offline: Boolean) {
        val ctx = ApplicationProvider.getApplicationContext<BrekayApp>()
        val library = Library(ctx)
        val fixtures = SourceTest.Fixtures()
        val source = YoutubeMusicSource(fixtures)
        val song = Song("Tijd Loopt", "Fresku", "", "VWySSadZhXs", 242)
        val wav = javaClass.getResource("/tone.wav")!!.readBytes()
        val file = library.path(song)
        if (offline) file.writeBytes(wav)
        val calls = AtomicInteger()
        val http = client.newBuilder().addInterceptor { chain ->
            calls.incrementAndGet()
            check(chain.request().url.host == "mock.googlevideo.com")
            Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1)
                .code(200).message("OK").body(wav.toResponseBody()).build()
        }.build()
        val upstream = DefaultDataSource.Factory(ctx, OkHttpDataSource.Factory(http))
        val resolver = StreamResolver(source, library)
        val factory = DefaultMediaSourceFactory(ctx).setDataSourceFactory {
            MusicDataSource(upstream.createDataSource(), resolver, allowOffline = true)
        }
        val renderer = MusicRenderers(ctx, library)
        val player = ExoPlayer.Builder(ctx, renderer).setMediaSourceFactory(factory)
            .setUsePlatformDiagnostics(false).build()
        val audio = ByteArrayOutputStream()
        val listener = ShadowAudioTrack.OnAudioDataWrittenListener { _, bytes, _ -> audio.write(bytes) }
        ShadowAudioTrack.addAudioDataListener(listener)
        try {
            player.skipSilenceEnabled = library.skipSilence
            player.setMediaItem(song.mediaItem())
            player.prepare()
            player.play()
            val main = shadowOf(Looper.getMainLooper())
            val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(12)
            while (audio.size() == 0 && player.playerError == null && System.nanoTime() < deadline) {
                main.idleFor(20, TimeUnit.MILLISECONDS)
                Thread.sleep(5)
            }
            player.playerError?.let { throw it }
            assertTrue("No audio reached AudioTrack, state ${player.playbackState}",
                audio.toByteArray().any { it.toInt() != 0 })
            val samples = renderer.trace.snapshot()
            assertTrue("No levels for the song clock", samples.isNotEmpty())
            assertTrue("Unexpected media origin: ${samples.first().ms}", samples.first().ms in 0L..100L)
            if (offline) {
                assertEquals(0, calls.get())
                assertEquals(0, fixtures.requests)
            } else {
                assertTrue(calls.get() > 0)
                assertTrue(fixtures.requests > 0)
            }
        } finally {
            ShadowAudioTrack.removeAudioDataListener(listener)
            player.release()
            file.delete()
        }
    }
}
