package id.brekay.music

import android.content.ActivityNotFoundException
import android.content.Intent
import androidx.core.net.toUri
import android.widget.Toast
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.graphics.Color
import androidx.compose.foundation.background
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay

@Composable
fun SearchScreen(search: SongSearch, actions: SongActions, open: (Mix) -> Unit, openList: (Playlist) -> Unit, catalog: List<Mix>) {
    val focus = LocalFocusManager.current
    var attempt by remember { mutableIntStateOf(0) }
    LaunchedEffect(search.query, attempt) {
        val query = search.query
        if (query.isNotBlank() && (search.busy || search.failed || attempt > 0)) {
            delay(500)
            search.submit(query)
        }
    }
    Column {
        PageTitle("Cari")
        Row(Modifier.padding(horizontal = inset).fillMaxWidth()
            .clip(RoundedCornerShape(12.dp)).background(Surface).tvFocus().heightIn(min = 52.dp)
            .padding(start = 14.dp), verticalAlignment = Alignment.CenterVertically) {
            Glyph(R.drawable.ic_search, size = 25, tint = Grey)
            BasicTextField(search.query, search::edit,
                Modifier.weight(1f).tvVerticalExit().padding(start = 10.dp, end = 6.dp),
                singleLine = true,
                textStyle = TextStyle(color = White, fontSize = 15.sp, fontFamily = Typeface, fontWeight = Bold),
                cursorBrush = SolidColor(Accent),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { focus.clearFocus() }),
                decorationBox = { content ->
                    Box {
                        if (search.query.isEmpty()) Label("Lagu, artis, playlist, podcast", 15, Bold, Grey)
                        content()
                    }
                })
            if (search.query.isNotEmpty()) Action(R.drawable.ic_close, "Bersihkan", 22, White) { search.edit("") }
        }
        Spacer(Modifier.height(13.dp))
        when {
            search.query.isBlank() -> {
                var category by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf("Semua") }
                Heading("Jelajahi mix")
                Choices(listOf("Semua", "Harian", "Populer", "Suasana"), category) { category = it }
                val entries = remember(category, catalog) {
                    when (category) {
                        "Harian" -> catalog.filter { it.art.startsWith("daily") }
                        "Populer" -> catalog.filter { it.art in setOf("viral", "mega", "hotID", "jawa") }
                        "Suasana" -> catalog.filter { it.category.isBlank() }
                        else -> catalog
                    }
                }
                key(category) { MixGrid(entries, open) }
            }
            else -> SearchResults(search, actions, openList) { attempt++ }
        }
    }
}

@Composable
fun Collection(history: Boolean, actions: SongActions, search: () -> Unit, back: () -> Unit) {
    val library = actions.library
    val tracks = if (history) library.recent else library.favorites
    var confirm by remember { mutableStateOf(false) }
    Column {
        if (history) PageTitle("Riwayat", back) {
            if (tracks.isNotEmpty()) Action(R.drawable.ic_delete_outline, "Hapus riwayat") { confirm = true }
        }
        if (tracks.isEmpty()) {
            Column(Modifier.verticalScroll(rememberScrollState())) {
            if (history) EmptyState(R.drawable.ic_history, "Belum ada riwayat",
                if (library.keepHistory) "Lagu yang kamu putar akan muncul di sini."
                else "Riwayat mendengarkan sedang dinonaktifkan.")
            else EmptyState(R.drawable.ic_favorite_border, "Simpan lagu favoritmu",
                "Ketuk ikon hati di samping lagu untuk menyimpannya di perangkat ini.") {
                PrimaryButton("Cari lagu", R.drawable.ic_search, search)
            }
            }
        } else {
            Row(Modifier.fillMaxWidth().padding(horizontal = inset, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Label(if (history) "Terakhir diputar" else "Lagu disukai", 19, Heavy)
                    Label("${tracks.size} lagu", 13, color = Grey)
                }
                PrimaryButton("Putar") { actions.playback.play(tracks) }
            }
            if (!history) Box(Modifier.padding(horizontal = inset)) {
                DownloadAll("favorites", "Lagu disukai", tracks, library)
            }
            LazyColumn { songRows(tracks, actions) }
        }
    }
    if (confirm) AlertDialog(onDismissRequest = { confirm = false },
        title = { Label("Hapus riwayat?", 21, Heavy) },
        text = { Label("Semua riwayat pemutaran di perangkat ini akan dihapus.", lines = 3) },
        confirmButton = { TextButton(modifier = Modifier.tvFocus(true), onClick = { library.clearHistory(); confirm = false }) { Text("Hapus") } },
        dismissButton = { TextButton(modifier = Modifier.tvFocus(true), onClick = { confirm = false }) { Text("Batal") } })
}

@Composable
private fun Setting(title: String, subtitle: String, enabled: Boolean, change: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().tvFocus().clickable { change(!enabled) }
        .padding(horizontal = inset, vertical = 14.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f).padding(end = 18.dp)) {
            Label(title, 16, Bold, lines = 2)
            Spacer(Modifier.height(4.dp))
            Label(subtitle, 13, color = Grey, lines = 4)
        }
        Switch(enabled, if (LocalTv.current) null else change)
    }
}

@Composable
fun Settings(library: Library, back: () -> Unit, equalizer: () -> Unit) {
    LazyColumn {
        item { PageTitle("Pengaturan", back) }
        item { AudioSettings(library) }
        item {
            Row(Modifier.fillMaxWidth().tvFocus().clickable(onClick = equalizer).padding(horizontal = inset, vertical = 14.dp),
                verticalAlignment = Alignment.CenterVertically) {
                Label("Equalizer", 16, Bold, modifier = Modifier.weight(1f))
                Label(if (library.eq.enabled) library.eq.name else "Nonaktif", 14, Bold, Accent)
                Glyph(R.drawable.ic_chevron_right, tint = Grey)
            }
        }
        item {
            Setting("Lewati bagian hening", "Persingkat jeda hening yang panjang di awal, tengah, atau akhir lagu.",
                library.skipSilence, library::setSkipSilenceEnabled)
        }
        item {
            Setting("Gapless", "Siapkan lagu berikutnya lebih awal. Aktifkan fade untuk memadukan dua lagu.",
                library.gapless, library::setGaplessEnabled)
        }
        item {
            Setting("Hemat data", "Pakai kualitas Low, batasi pencarian otomatis dan matikan tumpang tindih lagu.",
                library.dataSaver, library::saveData)
        }
        item {
            Setting("Bagikan statistik aktivitas",
                "Saat aktif, kirim ID acak, jenis perangkat dan versi tiap 5 menit. Tanpa nama atau lagu. Data dihapus setelah 30 hari tanpa aktivitas.",
                library.statistics.key != null, library.statistics::consent)
        }
        item {
            Setting("Simpan riwayat", "Gunakan 60 lagu terakhir dan jumlah pemutarannya untuk menyusun mix di perangkat ini.",
                library.keepHistory, library::enableHistory)
        }
        item {
            LocalUpdates.current?.let { updates ->
                Setting("Pembaruan otomatis", "Periksa versi $edition di GitHub setiap hari saat aplikasi dibuka.",
                    updates.enabled, updates::enable)
                Column(Modifier.padding(horizontal = inset)) {
                    updates.notice?.let { Label(it, 13, color = Grey, lines = 2) }
                    TextButton(onClick = {
                        if (updates.release != null) updates.visible = true else updates.checkNow(true)
                    }, enabled = !updates.busy, modifier = Modifier.tvFocus()) {
                        Text(if (updates.release == null) "Periksa sekarang" else "Lihat pembaruan", color = Accent)
                    }
                }
            }
        }
        item {
            Column(Modifier.padding(inset)) {
                HorizontalDivider(color = White.copy(.1f))
                Spacer(Modifier.height(24.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Glyph(R.drawable.mark, tint = Color.Unspecified)
                    Spacer(Modifier.width(9.dp))
                    Label("Brekay Music", 17, Heavy)
                    Spacer(Modifier.width(8.dp))
                    Label(BuildConfig.VERSION_NAME, 13, Bold, Grey)
                }
                Spacer(Modifier.height(12.dp))
                Label("NewPipe Extractor · GPLv3+\nMedia3, Coil, OkHttp, Material Icons · Apache 2.0\nPlus Jakarta Sans · SIL OFL   /   Foto · Unsplash",
                    12, color = Grey, lines = 8)
                Spacer(Modifier.height(28.dp))
                val context = LocalContext.current
                Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp))
                    .background(MixGradient).padding(horizontal = 14.dp, vertical = 9.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    Label("made by Zaim Azmi", 16, Bold, modifier = Modifier.weight(1f), lines = 2)
                    Action(R.drawable.ic_whatsapp, "Hubungi Zaim Azmi di WhatsApp", 29, White) {
                        val intent = Intent(Intent.ACTION_VIEW, "https://wa.me/62895364877049".toUri())
                        try {
                            context.startActivity(intent)
                        } catch (_: ActivityNotFoundException) {
                            Toast.makeText(context, "Pasang WhatsApp atau browser untuk membuka tautan ini.",
                                Toast.LENGTH_LONG).show()
                        }
                    }
                }
            }
        }
    }
}
