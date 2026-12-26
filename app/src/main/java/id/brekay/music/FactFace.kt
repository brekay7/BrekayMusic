package id.brekay.music

import android.content.ActivityNotFoundException
import android.content.Intent
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import kotlinx.coroutines.CancellationException

@Composable
internal fun FactFace(song: Song, playback: Playback, library: Library, edge: Dp, modifier: Modifier) {
    val resources = LocalContext.current.resources
    val seconds = playback.duration / 1000
    var retry by remember(song) { mutableIntStateOf(0) }
    var fact by remember(song, seconds) { mutableStateOf<SongFact?>(null) }
    var loading by remember(song, seconds) { mutableStateOf(true) }
    var failed by remember(song, seconds) { mutableStateOf(false) }
    LaunchedEffect(song, seconds, retry) {
        loading = true
        failed = false
        try {
            fact = FactCatalog.fetch(resources, song, seconds)
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (_: Exception) {
            failed = true
        } finally {
            loading = false
        }
    }
    val palette = LocalPlayerColors.current
    val compact = edge < 315.dp
    val corners = RoundedCornerShape(23.dp)
    Column(modifier.clip(corners)
        .background(palette.panel)
        .border(1.dp, palette.accent.copy(.45f), corners)
        .verticalScroll(rememberScrollState())
        .padding(if (compact) 16.dp else 23.dp),
        verticalArrangement = Arrangement.SpaceBetween) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Glyph(R.drawable.mark, size = 23, tint = Color.Unspecified)
            Spacer(Modifier.width(10.dp))
            Label("FAKTA LAGU", 11, Heavy, White, Modifier.weight(1f), spacing = 1.6)
            Glyph(R.drawable.ic_refresh, size = 20, tint = Grey)
        }
        Column(Modifier.padding(vertical = if (compact) 10.dp else 17.dp)) {
            val item = fact
            val story = when {
                item != null -> item.story
                loading -> "Mencari fakta lagu…"
                failed -> "Fakta lagu belum bisa dimuat."
                else -> "Belum ada fakta rilis yang cocok untuk rekaman ini."
            }
            Label(story, if (compact) 16 else 18, Bold, lines = Int.MAX_VALUE, spacing = -0.25)
            if (item != null) {
                Spacer(Modifier.height(8.dp))
                FlowRow(verticalArrangement = Arrangement.Center) {
                    if (item.source == "LRCLIB") {
                        Label("Sumber · LRCLIB", 13, Bold, Grey, Modifier.padding(vertical = 9.dp))
                    } else if (item.singleId > 0) {
                        SourceLink("Apple Music · Album", item.trackId)
                        SourceLink("Singel", item.singleId)
                    } else SourceLink("Apple Music", item.trackId)
                }
            } else if (failed) {
                Label("Coba lagi", 14, Bold, LocalPlayerColors.current.accent,
                    Modifier.tvFocus().clickable { retry++ }.padding(vertical = 12.dp))
            } else if (!loading) {
                library.plays[song.key]?.let { count ->
                    Label("Riwayat di perangkat ini mencatat $count kali pemutaran.", 14, color = Grey,
                        modifier = Modifier.padding(top = 10.dp), lines = Int.MAX_VALUE)
                }
            }
        }
        if (!compact) {
            val quality = when {
                song.isLocal -> song.qualityLabel()
                song.key in library.downloadsByKey -> "Tersimpan offline"
                else -> "Pilihan audio · ${library.quality.label}"
            }
            Column {
                Box(Modifier.fillMaxWidth().height(1.dp).background(White.copy(.1f)))
                Spacer(Modifier.height(12.dp))
                Label(listOfNotNull(clock(playback.duration).takeIf { seconds > 0 }, quality).joinToString("   •   "),
                    12, color = Grey, lines = Int.MAX_VALUE)
            }
        }
    }
}

@Composable
private fun SourceLink(text: String, trackId: Long) {
    val context = LocalContext.current
    Row(Modifier.clip(CircleShape).tvFocus().clickable(onClickLabel = "Buka sumber di Apple Music") {
        try {
            context.startActivity(Intent(Intent.ACTION_VIEW, "https://music.apple.com/id/song/$trackId".toUri()))
        } catch (_: ActivityNotFoundException) {
            Toast.makeText(context, "Tidak ada aplikasi untuk membuka tautan.", Toast.LENGTH_SHORT).show()
        }
    }.padding(end = 10.dp, top = 9.dp, bottom = 9.dp), verticalAlignment = Alignment.CenterVertically) {
        Label(text, 13, Bold, LocalPlayerColors.current.accent, lines = 2, modifier = Modifier.weight(1f, fill = false))
        Glyph(R.drawable.ic_chevron_right, size = 16, tint = LocalPlayerColors.current.accent)
    }
}
