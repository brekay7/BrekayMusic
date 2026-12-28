package id.brekay.music

import java.nio.ByteBuffer
import kotlin.math.abs
import kotlin.math.ln
import kotlin.math.sqrt

// Only a short sequence of loudness and treble measurements is retained. Never retain PCM.
private const val BLOCK_MS = 20
internal data class SoundBlock(val ms: Long, val level: Double, val treble: Double)

internal class SoundTrace(private val capacity: Int = 400) {
    private val blocks = ArrayDeque<SoundBlock>(capacity)
    private var startUs = 0L
    private var frames = 0
    private var energy = 0.0
    private var detail = 0.0

    @Synchronized fun clear() {
        blocks.clear()
        startUs = 0L
        resetBlock()
    }

    private fun resetBlock() {
        frames = 0
        energy = 0.0
        detail = 0.0
    }

    @Synchronized fun snapshot() = blocks.toList()

    // Called before EQ, silence skipping and speed changes. Absolute reads preserve the
    // position of the decoder's buffer. All work here is bounded by one PCM packet.
    @Synchronized fun append(pcm: ByteBuffer, ptsUs: Long, rate: Int, channels: Int) {
        if (rate !in 8000..192000 || channels !in 1..8 || ptsUs < -1_000_000) return
        val stride = channels * 2
        val count = pcm.remaining() / stride
        val size = rate * BLOCK_MS / 1000
        val expected = startUs + frames * 1_000_000L / rate
        if (abs(ptsUs - expected) > 12_000) clear()
        var pos = 0
        while (pos < count) {
            if (frames == 0) startUs = ptsUs + pos * 1_000_000L / rate
            val stop = minOf(count, pos + size - frames)
            var i = pos
            while (i + 1 < stop) {
                val index = pcm.position() + i * stride
                val x = pcm.getShort(index).toDouble()
                val delta = x - pcm.getShort(index + stride)
                energy += x * x
                detail += delta * delta
                i += 4
            }
            frames += stop - pos
            pos = stop
            if (frames == size) {
                if (blocks.size == capacity) blocks.removeFirst()
                blocks.addLast(SoundBlock(startUs / 1000, ln(1 + energy / size), ln(1 + detail / size)))
                startUs += size * 1_000_000L / rate
                resetBlock()
            }
        }
    }
}

// Signed result: the matching frame in the clip is at song time + offset.
// Center each band separately so a change in mastering volume doesn't change the match.
internal fun matchIntro(song: List<SoundBlock>, clip: List<SoundBlock>): Long? {
    val n = minOf(song.size, 300)
    if (n < 140 || clip.size < n) return null
    val begin = song.size - n
    val level = DoubleArray(n) { song[begin + it].level }
    val high = DoubleArray(n) { song[begin + it].treble }
    val a = level.average()
    val b = high.average()
    var power = 0.0
    for (i in 0 until n) {
        level[i] -= a
        high[i] -= b
        power += level[i] * level[i] + high[i] * high[i]
    }
    if (power < n * .12 || a < 4.0) return null
    val scores = DoubleArray(clip.size - n + 1)
    var best = 0
    for (start in scores.indices) {
        var product = 0.0
        var squared = 0.0
        var sum = 0.0
        var top = 0.0
        for (i in 0 until n) {
            val point = clip[start + i]
            sum += point.level
            top += point.treble
            product += point.level * level[i] + point.treble * high[i]
            squared += point.level * point.level + point.treble * point.treble
        }
        val variance = squared - (sum * sum + top * top) / n
        if (variance < n * .12 || sum < n * 4.0) continue
        scores[start] = product / sqrt(power * variance)
        if (scores[start] > scores[best]) best = start
    }
    // Reject silence, unrelated recordings and ambiguous repeated phrases.
    if (scores[best] < .76 || scores.indices.any {
            abs(it - best) > 6 && scores[it] > scores[best] - .065
        }) return null
    return clip[best].ms - song[begin].ms
}
