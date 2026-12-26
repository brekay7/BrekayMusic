package id.brekay.music

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.text.Normalizer

private val marks = Regex("""\p{M}+""")
private val punctuation = Regex("""[^\p{L}\p{N}]+""")
internal fun String.creditKey(): String = Normalizer.normalize(lowercase(), Normalizer.Form.NFD)
    .replace(marks, "").replace(punctuation, " ").trim()

private val separateCredits = Regex("""(?i)\s+(?:feat\.?|ft\.?|featuring|x)\s+|,\s+""")
private val withGuest = Regex("""(?i)\s+(?:feat\.?|ft\.?|featuring|x|&)\s+|,\s+""")
internal fun Song.leadArtist() = separateCredits.split(artist.artistName(), limit = 2).first().trim()

internal fun artistTracks(name: String, candidates: List<Song>): List<Song> {
    val target = name.creditKey()
    if (target.isEmpty()) return emptyList()
    return candidates.filter { song ->
        val credit = song.artist.artistName()
        credit.creditKey() == target || withGuest.split(credit).any { it.creditKey() == target }
    }.distinctBy { cleanTrack(it.title, it.artist).title.creditKey() }.distinctBy { it.key }
}

@Composable
internal fun ArtistLink(song: Song, size: Int, onArtist: (Song) -> Unit, color: Color = Grey) {
    val name = song.artist.artistName()
    if (song.leadArtist().creditKey().isEmpty()) {
        Label("Artis tidak diketahui", size, color = color)
        return
    }
    Row(Modifier.clip(CircleShape)
        .tvFocus().clickable(role = Role.Button, onClickLabel = "Lihat lagu ${song.leadArtist()}") { onArtist(song) }
        .heightIn(min = if (size >= 16) 36.dp else 28.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Label(name, size, color = color, modifier = Modifier.weight(1f, fill = false))
        Glyph(R.drawable.ic_chevron_right, size = size + 3, tint = color)
    }
}

@Composable
internal fun ArtistPage(seed: Song, source: MusicSource, actions: SongActions, close: () -> Unit,
    play: (List<Song>, Int) -> Unit) {
    if (seed.podcast && source is PodcastSource) {
        var watching by remember(seed.key) { mutableStateOf<Song?>(null) }
        PodcastChannel(seed, close, { watching = it }, play, source::moreFrom)
        watching?.let { VideoDialog(it, actions.playback) { watching = null } }
        return
    }
    BackHandler(onBack = close)
    val name = seed.leadArtist()
    val library = actions.library
    // Snapshot the order so toggling a favorite or changing the playing track never moves a row.
    val known = remember(seed) {
        listOf(seed) + library.downloaded + library.favorites + library.recent +
            actions.playback.queue + library.shelf.lists.flatMap { it.songs }
    }
    var online by remember(seed) { mutableStateOf<List<Song>>(emptyList()) }
    var attempt by remember(seed) { mutableIntStateOf(0) }
    var loading by remember(seed) { mutableStateOf(!seed.isLocal) }
    var failed by remember(seed) { mutableStateOf(false) }
    LaunchedEffect(seed, attempt) {
        if (seed.isLocal) return@LaunchedEffect
        loading = true
        failed = false
        try {
            online = withContext(Dispatchers.IO) { source.search(name) }
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (_: Exception) {
            failed = true
        } finally {
            loading = false
        }
    }
    // Prefer a playable result with a video ID over a title-only catalog entry.
    val songs = remember(known, online) {
        artistTracks(name, known + online + mixes.flatMap { it.songs } + viralSongs + megaSongs)
    }
    val current = actions.playback.song
    // Receive touches on empty parts of the page, keeping the controls underneath inactive.
    Column(Modifier.fillMaxSize().brekayBackground().safeDrawingPadding().pointerInput(Unit) { detectTapGestures {} },
        horizontalAlignment = Alignment.CenterHorizontally) {
        Column(Modifier.widthIn(max = 680.dp).fillMaxSize()) {
            Row(Modifier.fillMaxWidth().heightIn(min = 64.dp).padding(horizontal = 6.dp),
                verticalAlignment = Alignment.CenterVertically) {
                Action(R.drawable.ic_arrow_back, "Kembali dari artis", click = close)
                Label("LAGU ARTIS", 11, Heavy, modifier = Modifier.weight(1f), spacing = 1.5, center = true)
                Spacer(Modifier.width(48.dp))
            }
            LazyColumn(contentPadding = PaddingValues(bottom = 24.dp)) {
                item {
                    Row(Modifier.fillMaxWidth().padding(horizontal = inset, vertical = 16.dp),
                        verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f).padding(end = 10.dp)) {
                            Label(name, 34, Heavy, lines = 3)
                            Spacer(Modifier.height(5.dp))
                            Label(if (loading) "${songs.size} lagu  ·  Mencari lagu lain…" else "${songs.size} lagu",
                                14, color = Grey, lines = 2)
                        }
                        if (songs.isNotEmpty()) Box(Modifier.size(54.dp).clip(CircleShape).background(Neon)
                            .tvFocus().clickable { play(songs, 0) }, Alignment.Center) {
                            Glyph(R.drawable.ic_play_arrow, "Putar semua lagu $name", 34, Black)
                        }
                    }
                    if (failed) Row(Modifier.fillMaxWidth().padding(start = inset, end = 6.dp),
                        verticalAlignment = Alignment.CenterVertically) {
                        Label("Lagu dari internet belum bisa dimuat.", 13, color = Grey,
                            modifier = Modifier.weight(1f), lines = 2)
                        Action(R.drawable.ic_refresh, "Coba lagi mencari lagu artis", 22, White) { attempt++ }
                    }
                    HorizontalDivider(Modifier.padding(horizontal = inset, vertical = 10.dp), color = Surface)
                }
                itemsIndexed(songs, key = { _, entry -> entry.key }) { index, entry ->
                    SongRow(entry, entry.key == current?.key, { play(songs, index) }) {
                        LikeAction(entry, library)
                        Action(R.drawable.ic_more_horiz, "Opsi ${entry.title}", 24, Grey) { actions.options(entry) }
                    }
                }
            }
        }
    }
}
