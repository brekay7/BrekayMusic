package id.brekay.music

import org.junit.Assert.*
import org.junit.Test
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.abs
import kotlin.math.sin
import kotlin.random.Random

// Synthetic bursts, not a recording. The envelope is independent of sample rate and gain.
internal fun bursts(from: Int, ms: Int, rate: Int = 8000, gain: Double = 1.0, seed: Int = 17): ByteBuffer {
    val random = Random(seed)
    val levels = DoubleArray(2000) { random.nextDouble(.04, 1.0) }
    val out = ByteBuffer.allocate(ms * rate / 1000 * 2).order(ByteOrder.LITTLE_ENDIAN)
    repeat(out.capacity() / 2) { i ->
        val time = from + 1000.0 * i / rate
        val power = levels[(time.toInt() + 20_000) / 40]
        out.putShort((sin(time * 2.1) * gain * power * 24000).toInt().toShort())
    }
    out.flip()
    return out
}

internal fun wave(pcm: ByteBuffer): ByteArray {
    val size = pcm.remaining()
    val header = ByteBuffer.allocate(44 + size).order(ByteOrder.LITTLE_ENDIAN)
    header.put("RIFF".toByteArray()).putInt(size + 36).put("WAVEfmt ".toByteArray())
    header.putInt(16).putShort(1).putShort(1).putInt(8000).putInt(16000).putShort(2).putShort(16)
    return header.put("data".toByteArray()).putInt(size).put(pcm).array()
}

class VideoAlignmentTest {
    private fun trace(from: Int, duration: Int, rate: Int, pts: Long, gain: Double = 1.0, seed: Int = 17) =
        SoundTrace(4000).also { it.append(bursts(from, duration, rate, gain, seed), pts * 1000, rate, 1) }.snapshot()

    @Test fun detectsExtraIntroWithOtherSampleRateGainAndUnrelatedOutro() {
        val song = trace(5400, 6000, 44100, 5400)
        val clip = trace(-3751, 18300, 48000, 0, .46)
        assertTrue(abs(requireNotNull(matchIntro(song, clip)) - 3751) <= 20)
    }

    @Test fun detectsEarlierClipAndZeroOffset() {
        val song = trace(7200, 6500, 8000, 7200)
        assertEquals(-5220L, matchIntro(song, trace(5220, 14000, 8000, 0)))
        assertEquals(0L, matchIntro(song, trace(0, 15000, 8000, 0)))
    }

    @Test fun declinesSilenceAmbiguousRepeatsAndOtherRecordings() {
        val song = trace(0, 6000, 8000, 0)
        assertNull(matchIntro(song, song + song))
        assertNull(matchIntro(song, trace(0, 16000, 8000, 0, seed = 19)))
        assertNull(matchIntro(song, trace(0, 16000, 8000, 0, gain = 0.0)))
        assertNull(matchIntro(song.take(15), song))
    }

    @Test fun packetBoundariesDoNotChangeTheClockOrConsumeTheAudioBuffer() {
        val trace = SoundTrace()
        val pcm = bursts(0, 1800)
        val end = pcm.limit()
        while (pcm.hasRemaining()) {
            val start = pcm.position()
            pcm.limit(minOf(start + 598, end))
            trace.append(pcm, start.toLong() * 1_000_000 / 16000, 8000, 1)
            assertEquals(start, pcm.position())
            pcm.position(pcm.limit())
            pcm.limit(end)
        }
        assertEquals(90, trace.snapshot().size)
        assertEquals(1780L, trace.snapshot().last().ms)
        trace.append(bursts(16000, 1000), 16_000_000L, 8000, 1)
        assertEquals(16000L, trace.snapshot().first().ms)
    }
}
