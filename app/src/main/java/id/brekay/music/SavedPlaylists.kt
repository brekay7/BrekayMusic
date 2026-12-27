package id.brekay.music

import android.content.SharedPreferences
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.content.edit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

data class SavedPlaylist(val id: String, val title: String, val owner: String, val art: String,
    val songs: List<Song>, val mixDay: Long? = null) {
    fun encode() = JSONObject().put("id", id).put("title", title).put("owner", owner)
        .put("art", art).put("mixDay", mixDay).put("songs", JSONArray(songs.map(Song::encode))).toString()

    companion object {
        fun decode(raw: String) = JSONObject(raw).run {
            val items = getJSONArray("songs")
            SavedPlaylist(getString("id"), if (getString("id") == "mix:jawa") "Jawa Viral" else getString("title"),
                getString("owner"), getString("art"),
                List(items.length()) { Song.decode(items.getString(it)) },
                if (has("mixDay")) getLong("mixDay") else null)
        }
    }
}

class PlaylistShelf(private val prefs: SharedPreferences) {
    var lists by mutableStateOf(runCatching {
        val ids = JSONArray(prefs.getString("playlistIds", "[]"))
        List(ids.length()) { ids.getString(it) }.mapNotNull { id ->
            runCatching { SavedPlaylist.decode(prefs.getString("saved:$id", null)!!) }.getOrNull()
        }
    }.getOrDefault(emptyList()))
        private set

    fun save(entry: SavedPlaylist) {
        if (entry.title.isBlank() || (entry.songs.isEmpty() && !entry.editable)) return
        lists = listOf(entry) + lists.filterNot { it.id == entry.id }
        prefs.edit {
            putString("saved:${entry.id}", entry.encode())
            putString("playlistIds", JSONArray(lists.map { it.id }).toString())
        }
    }

    internal suspend fun refreshDaily(day: Long, daily: List<Mix>) {
        val stale = lists.filter { it.isDaily && (it.mixDay != day || it.songs.any(Song::retired)) }.map { it.id }.toSet()
        if (stale.isEmpty()) return
        val replacements = withContext(Dispatchers.Default) {
            daily.filter { "mix:${it.art}" in stale }.map { it.playlist(day) }
                .associate { it.id to (it to it.encode()) }
        }
        // Use the latest shelf so concurrent additions and removals are preserved.
        val editor = prefs.edit()
        lists = lists.map { old ->
            val replacement = replacements[old.id]
            if (replacement == null || (old.mixDay == day && old.songs.none(Song::retired))) old else {
                editor.putString("saved:${old.id}", replacement.second)
                replacement.first
            }
        }
        editor.apply()
    }

    fun remove(id: String) {
        lists = lists.filterNot { it.id == id }
        prefs.edit {
            remove("saved:$id")
            putString("playlistIds", JSONArray(lists.map { it.id }).toString())
        }
    }
}

@Composable
internal fun SavePlaylist(shelf: PlaylistShelf, entry: SavedPlaylist, removed: () -> Unit = {}) {
    val saved = shelf.lists.firstOrNull { it.id == entry.id }
    var confirm by remember(entry.id) { mutableStateOf(false) }
    val current = saved != null && (entry.isDaily || saved.songs == entry.songs)
    val text = when {
        current -> "Tersimpan"
        saved != null -> "Perbarui"
        else -> "Simpan"
    }
    TextButton(modifier = Modifier.tvFocus(true), onClick = { if (current) confirm = true else shelf.save(entry) }) {
        Glyph(if (current) R.drawable.ic_bookmark_filled else R.drawable.ic_bookmark,
            size = 20, tint = Accent)
        Spacer(Modifier.width(5.dp))
        Label(text, 14, Bold, Accent)
    }
    if (confirm) AlertDialog(onDismissRequest = { confirm = false },
        title = { Label("Hapus dari koleksi?", 20, Heavy) },
        text = { Label("Playlist ini akan hilang dari perangkat. Unduhan dan lagu yang disukai tetap ada.", lines = 5) },
        confirmButton = { TextButton(modifier = Modifier.tvFocus(true), onClick = { confirm = false; shelf.remove(entry.id); removed() }) { Text("Hapus") } },
        dismissButton = { TextButton(modifier = Modifier.tvFocus(true), onClick = { confirm = false }) { Text("Batal") } })
}

@Composable
internal fun SavedCollection(library: Library, open: (SavedPlaylist) -> Unit, search: () -> Unit) {
    var creating by remember { mutableStateOf(false) }
    if (creating) PlaylistName(library.shelf, close = { creating = false }, saved = open)
    TextButton(onClick = { creating = true }, modifier = Modifier.tvFocus(true).padding(horizontal = 12.dp)) {
        Glyph(R.drawable.ic_playlist_add, tint = Accent)
        Spacer(Modifier.width(10.dp))
        Label("Buat playlist", 16, Bold, Accent)
    }
    val entries = library.shelf.lists
    if (entries.isEmpty()) {
        EmptyState(R.drawable.ic_bookmark, "Belum ada playlist",
            "Buat playlist sendiri atau simpan playlist dan mix favoritmu.") {
            PrimaryButton("Cari playlist", R.drawable.ic_search, search)
        }
    } else LazyColumn {
        items(entries, key = { it.id }) { entry ->
            Row(Modifier.fillMaxWidth().tvFocus().clickable { open(entry) }.padding(inset, 9.dp),
                verticalAlignment = Alignment.CenterVertically) {
                PlaylistArt(entry, Modifier.size(66.dp).clip(RoundedCornerShape(10.dp)))
                Spacer(Modifier.width(14.dp))
                Column(Modifier.weight(1f)) {
                    Label(entry.title, 16, Bold)
                    Spacer(Modifier.height(4.dp))
                    Label("${entry.songs.size} lagu  ·  ${entry.owner}", 13, color = Grey)
                    if (entry.isDaily) Label("Diperbarui setiap hari", 12, Bold, Accent)
                }
                Glyph(R.drawable.ic_chevron_right, tint = Grey)
            }
        }
    }
}

@Composable
internal fun PlaylistArt(entry: SavedPlaylist, modifier: Modifier) {
    if (entry.art == PERSONAL || entry.art.startsWith("chart:") || entry.art.isBlank()) Mosaic(Mix(entry.title, PERSONAL, entry.songs), modifier)
    else Cover(entry.art, modifier)
}

@Composable
internal fun LocalPlaylist(entry: SavedPlaylist, actions: SongActions, back: () -> Unit, savedView: Boolean,
    transfers: Transfers = (LocalContext.current.applicationContext as BrekayApp).transfers,
    search: () -> Unit = {}) {
    var renaming by remember(entry.id) { mutableStateOf(false) }
    if (renaming) PlaylistName(actions.library.shelf, entry, close = { renaming = false })
    LazyColumn(contentPadding = PaddingValues(bottom = inset)) {
        item {
            PageTitle(if (savedView) "Playlist" else if (entry.art.startsWith("chart:")) "Tangga lagu" else "Mix Brekay", back)
            Column(Modifier.fillMaxWidth().padding(horizontal = inset),
                horizontalAlignment = Alignment.CenterHorizontally) {
                PlaylistArt(entry, Modifier.widthIn(max = 230.dp).fillMaxWidth().aspectRatio(1f)
                    .clip(RoundedCornerShape(17.dp)))
                Spacer(Modifier.height(16.dp))
                Label(entry.title, 27, Heavy, lines = 2, center = true)
                Spacer(Modifier.height(5.dp))
                Label("${entry.owner}  ·  ${entry.songs.size} lagu", 13, color = Grey)
                Spacer(Modifier.height(10.dp))
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (entry.songs.isNotEmpty()) PrimaryButton("Putar semua") { actions.playback.play(entry.songs) }
                    SavePlaylist(actions.library.shelf, entry) { if (savedView) back() }
                }
                DownloadAll(entry.id, entry.title, entry.songs, actions.library, transfers)
                if (entry.editable) {
                    Row {
                        TextButton(modifier = Modifier.tvFocus(true), onClick = search) { Text("Cari lagu") }
                        TextButton(modifier = Modifier.tvFocus(true), onClick = { renaming = true }) { Text("Ubah nama") }
                    }
                    if (entry.songs.isEmpty()) Label("Di hasil pencarian, ketuk ••• lalu pilih Tambahkan ke playlist.",
                        14, color = Grey, lines = 4, center = true)
                }
                Spacer(Modifier.height(14.dp))
            }
        }
        songRows(entry.songs, actions, playlist = true, editable = entry.takeIf { it.editable })
    }
}

@Composable
internal fun SaveQueueForm(queue: List<Song>, library: Library, close: () -> Unit) {
    var name by remember { mutableStateOf("") }
    Column(Modifier.fillMaxWidth().padding(inset)) {
        Label("Simpan antrean", 21, Heavy)
        Spacer(Modifier.height(10.dp))
        OutlinedTextField(name, { name = it.take(80) }, label = { Text("Nama playlist") },
            modifier = Modifier.fillMaxWidth(), singleLine = true)
        Spacer(Modifier.height(10.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
            TextButton(modifier = Modifier.tvFocus(true), onClick = close) { Text("Batal") }
            Button(modifier = Modifier.tvFocus(true), enabled = name.isNotBlank() && queue.isNotEmpty(), onClick = {
                library.shelf.save(SavedPlaylist("queue:${java.util.UUID.randomUUID()}", name.trim(),
                    "Playlist saya", PERSONAL, queue.toList()))
                close()
            }) { Text("Simpan") }
        }
    }
}
