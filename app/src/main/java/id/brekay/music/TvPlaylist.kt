package id.brekay.music

import androidx.activity.compose.BackHandler
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.key.*
import androidx.compose.ui.unit.dp

@Composable
internal fun TvPlaylist(entry: SavedPlaylist, actions: SongActions, back: () -> Unit,
    inLibrary: Boolean = false, reload: (() -> Unit)? = null, search: () -> Unit = {}) {
    var renaming by remember(entry.id) { mutableStateOf(false) }
    val shelf = actions.library.shelf
    val first = remember { FocusRequester() }
    val memory = LocalTvFocusMemory.current
    if (reload != null) LaunchedEffect(entry.id) {
        withFrameNanos { }
        if (memory?.restore() != true) first.requestFocus()
    }
    if (renaming) PlaylistName(shelf, entry, close = { renaming = false })
    Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(26.dp)) {
        Column(Modifier.weight(.39f).fillMaxHeight().clip(RoundedCornerShape(18.dp))
            .background(MixGradient).verticalScroll(rememberScrollState()).focusRequester(first).padding(16.dp),
            horizontalAlignment = Alignment.CenterHorizontally) {
            PlaylistArt(entry, Modifier.size(162.dp).clip(RoundedCornerShape(14.dp)))
            Spacer(Modifier.height(10.dp))
            Label(entry.title, 23, Heavy, lines = 2, center = true)
            Label("${entry.owner}  ·  ${entry.songs.size} lagu", 14, color = Grey, lines = 2, center = true)
            if (entry.isDaily) Label("Diperbarui setiap hari", 13, Bold, Accent)
            Spacer(Modifier.height(10.dp))
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (entry.songs.isNotEmpty()) PrimaryButton("Putar semua") { actions.playback.play(entry.songs) }
                SavePlaylist(shelf, entry) { if (inLibrary) back() }
            }
            DownloadAll(entry.id, entry.title, entry.songs, actions.library)
            if (entry.editable) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    TvButton("Cari lagu", click = search)
                    TvButton("Ubah nama") { renaming = true }
                }
            }
        }
        Column(Modifier.weight(.61f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Action(R.drawable.ic_arrow_back, "Kembali", click = back)
                Label("Daftar lagu", 21, Heavy, modifier = Modifier.weight(1f))
                if (reload != null) Action(R.drawable.ic_refresh, "Muat ulang", click = reload)
            }
            if (entry.songs.isEmpty()) Label("Pilih opsi lagu di Cari untuk menambahkannya.", 16, color = Grey)
            LazyColumn(Modifier.fillMaxSize()) {
                songRows(entry.songs, actions, playlist = true, editable = entry.takeIf { it.editable })
            }
        }
    }
}

@Composable
internal fun TvQueue(actions: SongActions, close: () -> Unit) {
    val playback = actions.playback
    val queue = playback.queue
    val list = rememberLazyListState(playback.index.coerceAtLeast(0))
    var save by remember { mutableStateOf(false) }
    var move by remember(queue) { mutableIntStateOf(-1) }
    if (save) TvDialog({ save = false }) { SaveQueueForm(queue, actions.library) { save = false } }
    val reorderFocus = remember { FocusRequester() }
    val headerFocus = remember { FocusRequester() }
    val moving = move in queue.indices
    var target by remember(move) { mutableIntStateOf(move) }
    BackHandler(moving) { move = -1; headerFocus.requestFocus() }
    if (moving) LaunchedEffect(move) {
        withFrameNanos { }
        reorderFocus.requestFocus()
    }
    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().focusRequester(headerFocus), verticalAlignment = Alignment.CenterVertically) {
            Action(R.drawable.ic_arrow_back, "Tutup antrean", click = close)
            Label("Antrean", 23, Heavy, modifier = Modifier.weight(1f))
            TvButton("Simpan", R.drawable.ic_bookmark) { save = true }
        }
        if (moving) {
            Label("↑ ↓ pilih posisi   ·   OK simpan   ·   Kembali batal", 14, Bold, Accent, Modifier.padding(8.dp))
            Box(Modifier.focusRequester(reorderFocus).onPreviewKeyEvent { event ->
                val step = when (event.key) {
                    Key.DirectionUp -> -1
                    Key.DirectionDown -> 1
                    Key.DirectionLeft, Key.DirectionRight -> return@onPreviewKeyEvent true
                    else -> return@onPreviewKeyEvent false
                }
                if (event.type == KeyEventType.KeyDown) {
                    target = (target + step).coerceIn(queue.indices)
                    list.requestScrollToItem(target)
                }
                true
            }) {
                TvButton("Pindah ke posisi ${target + 1} dari ${queue.size}", R.drawable.ic_drag) {
                    val from = move
                    val to = target
                    move = -1
                    headerFocus.requestFocus()
                    playback.move(from, to)
                    list.requestScrollToItem(to)
                }
            }
        } else Label(playback.radioTitle?.let { "Radio · $it" } ?: "${queue.size} lagu", 14, Bold, Grey,
            Modifier.padding(start = 10.dp, bottom = 8.dp))
        LazyColumn(Modifier.fillMaxSize(), state = list) {
            itemsIndexed(queue) { i, track ->
                SongRow(track, if (moving) i == target else i == playback.index, { playback.go(i); close() }) {
                    if (i == playback.index) Glyph(R.drawable.ic_equalizer, "Dipilih", 21, Accent)
                    Action(R.drawable.ic_drag, "Pindahkan ${track.title}", 25) { move = i }
                }
            }
        }
    }
}
