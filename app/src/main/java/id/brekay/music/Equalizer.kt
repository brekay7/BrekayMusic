@file:androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)

package id.brekay.music

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.input.key.*
import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor.AudioFormat
import androidx.media3.common.audio.BaseAudioProcessor
import java.nio.ByteBuffer
import kotlin.math.*

internal val frequencies = listOf(60, 150, 400, 1000, 2400, 15000)
internal val presets = linkedMapOf(
    "Datar" to listOf(0, 0, 0, 0, 0, 0),
    "Bass" to listOf(6, 4, 1, 0, 0, 0),
    "Pop" to listOf(-1, 2, 4, 3, 1, -1),
    "Rock" to listOf(5, 3, -2, -1, 3, 5),
    "Vokal" to listOf(-3, -2, 1, 4, 4, 0),
    "Akustik" to listOf(2, 1, 0, 2, 3, 4),
    "Elektronik" to listOf(5, 3, 0, -2, 2, 5)
)
internal data class EqState(val enabled: Boolean = false, val levels: List<Int> = presets.getValue("Datar")) {
    init { require(levels.size == frequencies.size && levels.all { it in -12..12 }) }
    val name get() = presets.entries.firstOrNull { it.value == levels }?.key ?: "Kustom"
}

// Peaking biquads in transposed direct form II. Each channel has its own delay state.
private class Peak(hz: Int, db: Int, rate: Int, channels: Int) {
    private val omega = 2 * PI * hz / rate
    private val alpha = sin(omega) / 2
    private val gain = 10.0.pow(db / 40.0)
    private val scale = 1 / (1 + alpha / gain)
    private val b0 = (1 + alpha * gain) * scale
    private val b1 = -2 * cos(omega) * scale
    private val b2 = (1 - alpha * gain) * scale
    private val a2 = (1 - alpha / gain) * scale
    private val z1 = DoubleArray(channels)
    private val z2 = DoubleArray(channels)
    fun sample(x: Double, c: Int): Double {
        val y = b0 * x + z1[c]
        z1[c] = b1 * (x - y) + z2[c]
        z2[c] = b2 * x - a2 * y
        return y
    }
}

internal class MusicEqualizer(private val settings: () -> EqState) : BaseAudioProcessor() {
    private var applied: EqState? = null
    private var filters = emptyArray<Peak>()
    private var headroom = 1.0

    override fun onConfigure(inputAudioFormat: AudioFormat): AudioFormat =
        if (inputAudioFormat.encoding == C.ENCODING_PCM_16BIT) inputAudioFormat else AudioFormat.NOT_SET

    override fun onFlush() { applied = null }

    override fun queueInput(inputBuffer: ByteBuffer) {
        // Media3 polls the chain before the first sample and while draining. Its empty
        // input can be the same shared buffer that replaceOutputBuffer(0) would return.
        if (!inputBuffer.hasRemaining()) return
        val preset = settings()
        val channels = inputAudioFormat.channelCount
        if (preset != applied) {
            applied = preset
            val rate = inputAudioFormat.sampleRate
            val active = frequencies.indices.filter { preset.enabled && preset.levels[it] != 0 && frequencies[it] < rate / 2 }
            filters = active.map { Peak(frequencies[it], preset.levels[it], rate, channels) }.toTypedArray()
            headroom = 10.0.pow(-(active.maxOfOrNull { preset.levels[it] } ?: 0).coerceAtLeast(0) / 20.0)
        }
        val out = replaceOutputBuffer(inputBuffer.remaining())
        if (filters.isEmpty()) out.put(inputBuffer)
        else while (inputBuffer.hasRemaining()) {
            for (c in 0 until channels) {
                var value = inputBuffer.short * headroom
                for (filter in filters) value = filter.sample(value, c)
                out.putShort(value.roundToInt().coerceIn(-32768, 32767).toShort())
            }
        }
        out.flip()
    }
}

@Composable
internal fun EqualizerSettings(library: Library, back: () -> Unit) {
    val state = library.eq
    val ink = if (state.enabled) Accent else Grey
    LazyColumn(contentPadding = PaddingValues(bottom = 22.dp)) {
        item {
            PageTitle("Equalizer", back)
            Row(Modifier.padding(horizontal = inset), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Label(state.name, 18, Heavy)
                    Label(if (state.enabled) "Aktif" else "Nonaktif", 13, color = Grey)
                }
                Switch(state.enabled, { library.changeEq(state.copy(enabled = it)) },
                    Modifier.tvFocus(true).semantics { contentDescription = "Aktifkan equalizer" })
            }
            Spacer(Modifier.height(16.dp))
            LazyRow(contentPadding = PaddingValues(horizontal = inset), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                presets.forEach { (name, levels) ->
                    item { Pill(name, state.name == name) { library.changeEq(EqState(true, levels)) } }
                }
            }
            Canvas(Modifier.padding(horizontal = inset, vertical = 18.dp).fillMaxWidth().height(132.dp)
                .clip(RoundedCornerShape(16.dp)).background(Surface).padding(18.dp)) {
                val step = size.width / (frequencies.size - 1)
                fun point(i: Int) = Offset(step * i, size.height * (12 - state.levels[i]) / 24f)
                for (i in 0..4) drawLine(White.copy(if (i == 2) .25f else .08f),
                    Offset(0f, i * size.height / 4), Offset(size.width, i * size.height / 4), 1.dp.toPx())
                for (i in frequencies.indices) {
                    if (i > 0) drawLine(ink, point(i - 1), point(i), 2.dp.toPx())
                    drawCircle(ink, 5.dp.toPx(), point(i))
                }
            }
        }
        items(frequencies.size) { i ->
            val hz = frequencies[i]
            val db = state.levels[i]
            Row(Modifier.padding(horizontal = inset), verticalAlignment = Alignment.CenterVertically) {
                Label("$hz Hz", 13, Bold, modifier = Modifier.width(74.dp))
                fun adjust(level: Int) {
                    val updated = state.levels.toMutableList().apply { set(i, level.coerceIn(-12, 12)) }
                    library.changeEq(EqState(true, updated))
                }
                val remote = if (!LocalTv.current) Modifier else Modifier.tvFocus().tvVerticalExit()
                    .onPreviewKeyEvent { event ->
                        val step = when (event.key) {
                            Key.DirectionLeft -> -1
                            Key.DirectionRight -> 1
                            else -> return@onPreviewKeyEvent false
                        }
                        if (event.type == KeyEventType.KeyDown) adjust(db + step)
                        true
                    }
                Slider(db.toFloat(), { level -> adjust(level.roundToInt()) },
                    valueRange = -12f..12f, steps = 23,
                    modifier = Modifier.weight(1f).then(remote).semantics { contentDescription = "Atur $hz Hz" })
                Label((if (db > 0) "+" else "") + "$db dB", 12, Bold, ink, Modifier.width(56.dp), center = true)
            }
        }
        item {
            TextButton(onClick = { library.changeEq(EqState(state.enabled)) }, modifier = Modifier.tvFocus(true).padding(start = 10.dp)) {
                Label("Atur ulang", 15, Bold, Accent)
            }
            Label(if (LocalTv.current) "Gunakan ← → untuk mengatur dB dan ↑ ↓ untuk berpindah frekuensi." else "Memilih preset atau menggeser frekuensi akan mengaktifkan equalizer.", 13,
                color = Grey, modifier = Modifier.padding(horizontal = inset), lines = 4)
        }
    }
}
