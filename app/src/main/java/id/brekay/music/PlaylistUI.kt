package id.brekay.music

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.*

@Composable
fun Choices(items: List<String>, selected: String, choose: (String) -> Unit) {
    LazyRow(contentPadding = PaddingValues(horizontal = inset, vertical = 5.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        items(items) { name -> Pill(name, name == selected) { choose(name) } }
    }
    Spacer(Modifier.height(8.dp))
}

@Composable
fun PlaylistRow(entry: Playlist, open: (Playlist) -> Unit) {
    Row(Modifier.fillMaxWidth().tvFocus().clickable { open(entry) }.padding(horizontal = inset, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Cover(entry.artwork, Modifier.size(58.dp).clip(RoundedCornerShape(8.dp)))
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Label(entry.title, 15, Bold, lines = 2)
            Spacer(Modifier.height(4.dp))
            val credit = entry.owner.ifBlank { "Playlist publik" }
            Label(if (entry.count >= 0) "$credit  •  ${entry.count} item" else credit, 13, color = Grey)
        }
        Glyph(R.drawable.ic_chevron_right, tint = Grey)
    }
}

@Composable
fun SearchResults(search: SongSearch, actions: SongActions, open: (Playlist) -> Unit, retry: () -> Unit) {
    val filter = search.filter
    val showSongs = filter == "Semua" || filter == "Lagu"
    val showLists = filter == "Semua" || filter == "Playlist"
    val showSpoken = filter == "Semua" || filter == "Podcast"
    val podcasts = search.episodes
    val episodes = remember(podcasts) { podcasts.map { it.song } }
    Choices(listOf("Semua", "Lagu", "Playlist", "Podcast"), filter) { search.filter = it }
    val tracks = search.songs.filter { actions.library.available.allowed(it) || it.key in actions.library.downloadsByKey }
    val playlists = search.playlists
    val empty = (!showSpoken || podcasts.isEmpty()) && (!showLists || playlists.isEmpty()) && (!showSongs || tracks.isEmpty())
    val problem = (showSpoken && search.episodeError) || (showLists && search.playlistsFailed) || (showSongs && search.songsFailed)
    if (search.busy) LinearProgressIndicator(Modifier.fillMaxWidth(), color = Accent)
    key(filter, search.query) {
        LazyColumn(contentPadding = PaddingValues(bottom = 16.dp)) {
            if (!search.busy && empty) {
                item {
                    if (problem) EmptyState(R.drawable.ic_search, "Pencarian gagal",
                        "Katalog belum bisa diakses. Periksa koneksi internetmu.") {
                        PrimaryButton("Coba lagi", R.drawable.ic_refresh, retry)
                    } else EmptyState(R.drawable.ic_search, "Tidak ada hasil", "Coba judul atau nama artis lain.")
                }
            } else {
                if (showSongs && tracks.isNotEmpty()) {
                    val preview = filter == "Semua" && (podcasts.isNotEmpty() || playlists.isNotEmpty())
                    item {
                        Heading("Lagu", if (preview && tracks.size > 2) ({ search.filter = "Lagu" }) else null)
                    }
                    songRows(if (preview) tracks.take(2) else tracks, actions)
                }
                if (showLists && playlists.isNotEmpty()) {
                    item {
                        Heading("Playlist publik", if (showSongs && playlists.size > 2)
                            ({ search.filter = "Playlist" }) else null)
                    }
                    items(if (showSongs) playlists.take(2) else playlists) { PlaylistRow(it, open) }
                }
                if (showSpoken && podcasts.isNotEmpty()) {
                    item { Heading("Episode podcast", if (filter == "Semua" && podcasts.size > 2)
                        ({ search.filter = "Podcast" }) else null) }
                    items(if (filter == "Semua") podcasts.take(2) else podcasts) { episode ->
                        val song = episode.song
                        val index = episodes.indexOf(song)
                        Row(Modifier.fillMaxWidth().padding(horizontal = inset, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically) {
                            Row(Modifier.weight(1f).tvFocus().clickable { actions.playback.watch(episodes, index) },
                                verticalAlignment = Alignment.CenterVertically) {
                                Box(Modifier.width(96.dp).aspectRatio(16f / 9f).clip(RoundedCornerShape(8.dp))) {
                                    SongCover(song, Modifier.matchParentSize())
                                    Box(Modifier.matchParentSize().background(Black.copy(.3f)), Alignment.Center) {
                                        Glyph(R.drawable.ic_play_arrow, "Tonton ${song.title}", 30)
                                    }
                                }
                                Column(Modifier.weight(1f).padding(start = 12.dp)) {
                                    Label(song.title, 14, Heavy, lines = 2)
                                    Label(song.artist, 12, color = Grey)
                                }
                            }
                            Action(R.drawable.ic_podcast, "Dengarkan ${song.title}", 23, Accent) {
                                actions.playback.play(episodes, index)
                            }
                        }
                    }
                }
                if (filter == "Semua" && tracks.size > 2 && (podcasts.isNotEmpty() || playlists.isNotEmpty())) {
                    item { Heading("Lagu lainnya") }
                    songRows(tracks.drop(2), actions)
                }
                if (problem && !search.busy) item {
                    val missing = if (showLists && search.playlistsFailed) "Playlist" else if (showSongs && search.songsFailed) "Lagu" else "Podcast"
                    TextButton(onClick = retry, modifier = Modifier.tvFocus(true).padding(horizontal = 10.dp)) {
                        Label("$missing gagal dimuat. Coba lagi", 14, Bold, Accent)
                    }
                }
            }
        }
    }
}

@Composable
fun PlaylistDetail(entry: Playlist, source: MusicSource, actions: SongActions, back: () -> Unit,
    retainedTracks: MutableState<List<Song>>? = null) {
    var attempt by remember(entry) { mutableIntStateOf(0) }
    val trackState: MutableState<List<Song>> = retainedTracks ?: remember(entry) { mutableStateOf(emptyList()) }
    var tracks: List<Song> by trackState
    var loading by remember(entry) { mutableStateOf(tracks.isEmpty()) }
    var error by remember(entry) { mutableStateOf("") }
    LaunchedEffect(entry, attempt) {
        if (attempt == 0 && tracks.isNotEmpty()) return@LaunchedEffect
        loading = true
        error = ""
        try {
            tracks = withContext(Dispatchers.IO) { source.playlistSongs(entry.id) }
        } catch (e: CancellationException) { throw e }
        catch (e: Exception) {
            error = "Periksa koneksi dan ketersediaan playlist ini."
        }
        loading = false
    }
    if (LocalTv.current && !loading && error.isBlank() && tracks.isNotEmpty()) {
        TvPlaylist(SavedPlaylist("web:${entry.id}", entry.title, entry.owner.ifBlank { "Playlist publik" },
            entry.artwork, tracks), actions, back, reload = { attempt++ })
        return
    }
    Column {
        PageTitle("Playlist", back) {
            if (!loading && error.isBlank()) Action(R.drawable.ic_refresh, "Muat ulang") { attempt++ }
        }
        LazyColumn(contentPadding = PaddingValues(bottom = inset)) {
            item {
                Column(Modifier.fillMaxWidth().padding(horizontal = inset),
                    horizontalAlignment = Alignment.CenterHorizontally) {
                    Cover(entry.artwork, Modifier.size(185.dp).clip(RoundedCornerShape(14.dp)))
                    Spacer(Modifier.height(15.dp))
                    Label(entry.title, 24, Heavy, lines = 3, center = true)
                    Spacer(Modifier.height(6.dp))
                    val count = if (!loading && error.isBlank()) "  •  ${tracks.size} lagu" else ""
                    Label(entry.owner.ifBlank { "Playlist publik" } + count, 14, color = Grey, lines = 2, center = true)
                    Spacer(Modifier.height(16.dp))
                    when {
                        loading -> CircularProgressIndicator(color = Accent)
                        error.isNotEmpty() -> {
                            Label(error, color = Grey, lines = 4, center = true)
                            Spacer(Modifier.height(14.dp))
                            PrimaryButton("Coba lagi", R.drawable.ic_refresh) { attempt++ }
                        }
                        tracks.isEmpty() -> Label("Tidak ada lagu yang tersedia.", color = Grey)
                        else -> Row(verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            PrimaryButton("Putar semua") { actions.playback.play(tracks) }
                            SavePlaylist(actions.library.shelf, SavedPlaylist("web:${entry.id}", entry.title,
                                entry.owner.ifBlank { "Playlist publik" }, entry.artwork, tracks))
                        }
                    }
                    if (!loading && error.isBlank()) DownloadAll("web:${entry.id}", entry.title, tracks, actions.library)
                    Spacer(Modifier.height(14.dp))
                }
            }
            songRows(tracks, actions, playlist = true)
        }
    }
}
