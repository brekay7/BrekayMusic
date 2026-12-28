package id.brekay.music

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp

internal enum class VideoPanel(val title: String) {
    MAIN("Setelan video"), QUALITY("Kualitas video"), RATE("Kecepatan video"), TEXT("Takarir"), SYNC("Sinkronisasi video")
}

internal fun syncLabel(ms: Long): String {
    val value = java.lang.String.format(java.util.Locale.US, "%+.2f", ms / 1000.0).replace('.', ',')
    return if (ms == 0L) "0 detik" else "$value detik"
}

internal fun speedLabel(speed: Float) = speed.toString().removeSuffix(".0") + "×"

@Composable
internal fun VideoSettings(state: VideoSession, panel: VideoPanel, focus: FocusRequester,
    tracks: List<CaptionTrack>, current: CaptionTrack?, choose: (CaptionTrack?) -> Unit,
    open: (VideoPanel?) -> Unit) {
    val variants = remember(state.choices) { state.choices.distinctBy { it.height }.sortedByDescending { it.height } }
    Column(Modifier.fillMaxSize().background(Color(0xF513111A)).padding(horizontal = 8.dp)) {
        Row(Modifier.fillMaxWidth().height(40.dp), verticalAlignment = Alignment.CenterVertically) {
            if (panel != VideoPanel.MAIN) Action(R.drawable.ic_arrow_back, "Kembali ke setelan", 20) { open(VideoPanel.MAIN) }
            Label(panel.title, 14, Heavy, modifier = Modifier.weight(1f).padding(start = 8.dp))
            Action(R.drawable.ic_close, "Tutup setelan", 21) { open(null) }
        }
        key(panel) {
            Column(Modifier.weight(1f).focusRequester(focus).verticalScroll(rememberScrollState())) {
                when (panel) {
                    VideoPanel.MAIN -> {
                        SettingChoice(VideoPanel.QUALITY.title, state.selected?.let { "${it.height}p" } ?: "Memuat…",
                            enabled = variants.isNotEmpty()) { open(VideoPanel.QUALITY) }
                        SettingChoice(VideoPanel.RATE.title, speedLabel(state.speed)) { open(VideoPanel.RATE) }
                        if (state.canAlign) SettingChoice(VideoPanel.SYNC.title,
                            if (state.matching) "Mencocokkan…" else syncLabel(state.offsetMs)) { open(VideoPanel.SYNC) }
                        SettingChoice("Takarir", current?.label ?: if (tracks.isEmpty()) "Tidak tersedia" else "Nonaktif",
                            enabled = tracks.isNotEmpty()) { open(VideoPanel.TEXT) }
                    }
                    VideoPanel.QUALITY -> variants.forEach { variant ->
                        val active = state.selected?.height == variant.height
                        SettingChoice("${variant.height}p", active = active) {
                            if (!active) state.select(variant)
                            open(null)
                        }
                    }
                    VideoPanel.RATE -> videoRates.forEachIndexed { index, speed ->
                        SettingChoice(speedLabel(speed), active = speed == state.speed) {
                            state.rate(index - videoRates.indexOf(state.speed))
                            open(null)
                        }
                    }
                    VideoPanel.SYNC -> {
                        val status = when {
                            state.manual -> "Manual"
                            state.matching -> "Mencocokkan…"
                            state.matched -> "Otomatis"
                            else -> "Belum cocok"
                        }
                        SettingChoice("Cocokkan otomatis", status, enabled = !state.matching) { state.realign() }
                        Label("Posisi gambar  ·  " + syncLabel(state.offsetMs), 13, Bold,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp))
                        Row {
                            for (step in listOf(-1000L, -100L, 100L, 1000L)) {
                                Box(Modifier.weight(1f).heightIn(min = 44.dp).tvFocus()
                                    .semantics { contentDescription = "Geser gambar " + syncLabel(step) }
                                    .clickable { state.nudge(step) }, Alignment.Center) {
                                    Label(when (step) {
                                        -1000L -> "−1 dtk"
                                        -100L -> "−0,1"
                                        100L -> "+0,1"
                                        else -> "+1 dtk"
                                    }, 13, Heavy, White)
                                }
                            }
                        }
                        Label("Jika gambar terlambat, tekan +. Jika terlalu cepat, tekan −.", 12, color = Grey,
                            modifier = Modifier.padding(horizontal = 10.dp), lines = 2)
                    }
                    VideoPanel.TEXT -> {
                        SettingChoice("Nonaktif", active = current == null) { choose(null); open(null) }
                        for (track in tracks) SettingChoice(track.label, active = track == current) { choose(track); open(null) }
                    }
                }
            }
        }
    }
}

@Composable
private fun SettingChoice(title: String, value: String = "", active: Boolean = false,
    enabled: Boolean = true, click: () -> Unit) {
    Row(Modifier.fillMaxWidth().heightIn(min = 40.dp).tvFocus()
        .semantics { contentDescription = title }.clickable(enabled = enabled, onClick = click)
        .padding(horizontal = 10.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Label(title, 13, Bold, if (active) Accent else if (enabled) White else Grey, Modifier.weight(1f))
        if (active) Label("✓", 15, Bold, Accent)
        if (value.isNotEmpty()) {
            Label(value, 12, color = Grey, modifier = Modifier.widthIn(max = 145.dp))
            if (enabled) Glyph(R.drawable.ic_chevron_right, size = 18, tint = Grey)
        }
    }
}
