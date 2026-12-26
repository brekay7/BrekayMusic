@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)

package id.brekay.music

import android.widget.Toast
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import java.util.UUID

internal val SavedPlaylist.editable get() = id.startsWith("mine:") || id.startsWith("queue:")

internal fun PlaylistShelf.named(name: String, existing: SavedPlaylist? = null, song: Song? = null): SavedPlaylist? {
    val title = name.trim()
    if (title.isEmpty() || title.length > 80 || existing?.editable == false ||
        lists.any { it.editable && it.id != existing?.id && it.title.equals(title, true) }) return null
    return (existing?.copy(title = title) ?: SavedPlaylist("mine:${UUID.randomUUID()}", title,
        "Playlist saya", PERSONAL, listOfNotNull(song))).also(::save)
}

internal fun SavedPlaylist.containsTrack(song: Song) = songs.any {
    it.key == song.key || (!song.isLocal && !it.isLocal && it.identity() == song.identity())
}

@Composable
internal fun PlaylistName(shelf: PlaylistShelf, existing: SavedPlaylist? = null, song: Song? = null,
    close: () -> Unit, saved: (SavedPlaylist) -> Unit = {}) {
    var value by rememberSaveable { mutableStateOf(existing?.title.orEmpty()) }
    val taken = shelf.lists.any { it.editable && it.id != existing?.id && it.title.equals(value.trim(), true) }
    BrekaySheet(close, expanded = true) {
        Column(Modifier.fillMaxWidth().padding(inset)) {
            Label(if (existing == null) "Playlist baru" else "Ubah nama", 21, Heavy)
            Spacer(Modifier.height(10.dp))
            OutlinedTextField(value, { value = it.take(80) }, modifier = Modifier.fillMaxWidth(),
                singleLine = true, isError = taken, label = { Text("Nama playlist") })
            if (taken) Text("Nama sudah digunakan")
            Spacer(Modifier.height(12.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                TextButton(modifier = Modifier.tvFocus(true), onClick = close) { Text("Batal") }
                Button(modifier = Modifier.tvFocus(true), enabled = value.isNotBlank() && !taken, onClick = {
                    shelf.named(value, existing, song)?.let { close(); saved(it) }
                }) { Text("Simpan") }
            }
        }
    }
}

@Composable
internal fun PlaylistPicker(song: Song, shelf: PlaylistShelf, close: () -> Unit) {
    var creating by remember { mutableStateOf(false) }
    val context = LocalContext.current
    fun notifySaved(entry: SavedPlaylist) {
        Toast.makeText(context, "Ditambahkan ke ${entry.title}", Toast.LENGTH_SHORT).show()
    }
    if (creating) {
        PlaylistName(shelf, song = song, close = { creating = false }) { notifySaved(it); close() }
        return
    }
    AlertDialog(onDismissRequest = close, title = { Label("Tambahkan ke playlist", 20, Heavy, lines = 2) },
        text = {
            LazyColumn(Modifier.fillMaxWidth().heightIn(max = 360.dp)) {
                item { TextButton(modifier = Modifier.tvFocus(true), onClick = { creating = true }) {
                    Glyph(R.drawable.ic_playlist_add, tint = Accent)
                    Spacer(Modifier.width(8.dp))
                    Label("Buat playlist", 16, Bold, Accent)
                } }
                items(shelf.lists.filter { it.editable }, key = { it.id }) { entry ->
                    val included = entry.containsTrack(song)
                    Column(Modifier.fillMaxWidth().tvFocus().clickable(enabled = !included) {
                        shelf.save(entry.copy(songs = entry.songs + song))
                        notifySaved(entry)
                        close()
                    }.padding(vertical = 10.dp)) {
                        Label(entry.title, 16, Bold)
                        Label(if (included) "Sudah ditambahkan" else "${entry.songs.size} lagu", 13, color = Grey)
                    }
                }
            }
        }, confirmButton = { TextButton(modifier = Modifier.tvFocus(true), onClick = close) { Text("Tutup") } })
}

@Composable
internal fun RemoveTrack(entry: SavedPlaylist, index: Int, shelf: PlaylistShelf) {
    val song = entry.songs[index]
    var confirm by remember(entry.id, song.key) { mutableStateOf(false) }
    Action(R.drawable.ic_close, "Keluarkan ${song.title}", 20, Grey) { confirm = true }
    if (confirm) AlertDialog(onDismissRequest = { confirm = false },
        title = { Label("Keluarkan dari playlist?", 19, Heavy, lines = 2) },
        text = { Label(song.title, lines = 3) },
        confirmButton = { TextButton(modifier = Modifier.tvFocus(true), onClick = {
            shelf.save(entry.copy(songs = entry.songs.toMutableList().apply { removeAt(index) }))
            confirm = false
        }) { Text("Keluarkan") } },
        dismissButton = { TextButton(modifier = Modifier.tvFocus(true), onClick = { confirm = false }) { Text("Batal") } })
}

@Composable
internal fun BrekaySheet(close: () -> Unit, expanded: Boolean = false, content: @Composable () -> Unit) {
    if (LocalTv.current) TvDialog(close, content)
    else ModalBottomSheet(onDismissRequest = close, containerColor = Surface,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = expanded)) { content() }
}
