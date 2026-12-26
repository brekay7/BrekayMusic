package id.brekay.music

import androidx.compose.foundation.clickable
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import kotlin.math.PI
import kotlin.math.sin

enum class AudioQuality(val label: String, val kbps: Int?, val detail: String) {
    LOW("Low", 64, "Sekitar 64 kbps"),
    NORMAL("Normal", 96, "Sekitar 96 kbps"),
    HIGH("High", 128, "Sekitar 128 kbps"),
    VERY_HIGH("Very High", null, "Bitrate tertinggi yang tersedia")
}

internal fun fadeGain(position: Long, duration: Long, fadeMs: Int): Float {
    if (fadeMs <= 0) return 1f
    val ramp = if (duration > 0) minOf(fadeMs.toLong(), duration / 3) else fadeMs.toLong()
    if (ramp <= 0) return 1f
    val remaining = if (duration > 0) duration - position else Long.MAX_VALUE
    val fraction = minOf(position, remaining).coerceIn(0L, ramp).toDouble() / ramp
    return sin(fraction * PI / 2).toFloat()
}

@Composable
internal fun AudioSettings(library: Library) {
    var panel by remember { mutableStateOf("") }
    val fades = mapOf(0 to "Nonaktif", 600 to "0,6 detik", 1200 to "1,2 detik",
        2000 to "2 detik", 3000 to "3 detik", 5000 to "5 detik")
    val fade = "Fade in & fade out"
    val quality = "Kualitas audio"
    for (name in listOf(fade, quality)) {
        Row(Modifier.fillMaxWidth().tvFocus().clickable { panel = name }.padding(horizontal = inset, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically) {
            Label(name, 16, Bold, modifier = Modifier.weight(1f), lines = 2)
            Label(if (name == fade) fades[library.fadeMs].orEmpty() else library.quality.label, 14, Bold, Accent)
            Glyph(R.drawable.ic_chevron_right, tint = Grey)
        }
    }
    if (panel.isNotBlank()) {
        AlertDialog(onDismissRequest = { panel = "" }, title = { Label(panel, 21, Heavy) }, text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Label(if (panel == fade) "Dengan Gapless aktif, lagu akan bertumpuk sesuai durasi ini jika audio siap dan Hemat data mati."
                    else "Berlaku saat memuat audio dan unduhan baru. Bitrate mengikuti sumber.",
                    13, color = Grey, lines = 4)
                Spacer(Modifier.height(9.dp))
                if (panel == fade) fades.forEach { (ms, text) ->
                    AudioOption(text, "", library.fadeMs == ms) { library.setTransition(ms); panel = "" }
                } else AudioQuality.entries.forEach { level ->
                    AudioOption(level.label, level.detail, level == library.quality) {
                        library.chooseQuality(level)
                        panel = ""
                    }
                }
            }
        }, confirmButton = { TextButton(modifier = Modifier.tvFocus(true), onClick = { panel = "" }) { Text("Tutup") } })
    }
}

@Composable
private fun AudioOption(title: String, desc: String, selected: Boolean, choose: () -> Unit) {
    Row(Modifier.fillMaxWidth().tvFocus().clickable(onClick = choose).heightIn(min = 46.dp).padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically) {
        RadioButton(selected, null)
        Column(Modifier.padding(start = 12.dp)) {
            Label(title, 15, Bold, if (selected) Accent else White)
            if (desc.isNotBlank()) Label(desc, 12, color = Grey, lines = 2)
        }
    }
}
