package id.brekay.music

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlin.random.Random

// Per-mix counts are constant. Scoring only needs to visit the listener's top tracks.
private val mixProfiles by lazy {
    mixes.associate { mix ->
        mix.art to (mix.songs.groupingBy { it.leadArtist().lowercase() }.eachCount() to
            mix.songs.map { it.identity() }.toSet())
    }
}

internal class HomeFeed {
    var round by mutableIntStateOf(Random.nextInt(1_000_000))
        private set
    var recommendationRound by mutableIntStateOf(round)
        private set
    private var shown = emptyList<Song>()
    var previous = emptyList<Song>()
        private set
    private var lastRefresh = android.os.SystemClock.elapsedRealtime()
    private val results = android.util.LruCache<String, List<Song>>(5)

    fun refreshRecommendations() {
        previous = shown
        recommendationRound++
    }

    fun refresh() {
        refreshRecommendations()
        round++
        results.evictAll()
        lastRefresh = android.os.SystemClock.elapsedRealtime()
    }

    fun refreshIfStale() {
        if (android.os.SystemClock.elapsedRealtime() - lastRefresh >= 30 * 60_000L) refresh()
    }

    fun note(songs: List<Song>) { shown = songs }

    suspend fun query(search: SongSearch, query: String): List<Song> {
        results.get(query)?.let { return it }
        val songs = search.discover(query).filter { it.seconds == 0L || it.seconds in 55..720 }
        if (songs.isNotEmpty()) results.put(query, songs)
        return songs
    }

    fun order(mood: String, ranked: List<Song> = emptyList()): List<Mix> {
        val items = moods.getValue(mood).map { mixes[it] }
        val offset = if (mood == "Semua") Math.floorMod(round, items.size) else 0
        val rotated = items.drop(offset) + items.take(offset)
        if (ranked.isEmpty()) return rotated
        val top = ranked.take(15)
        val artists = top.map { it.leadArtist().lowercase() }.withIndex().distinctBy { it.value }
        val songs = top.map { it.identity() }.toSet()
        val scores = rotated.associate { mix ->
            val (counts, titles) = mixProfiles.getValue(mix.art)
            val score = artists.sumOf { (i, artist) -> (16 - i) * (counts[artist] ?: 0) }
            mix.art to score + 25 * songs.count { it in titles }
        }
        val sorted = rotated.sortedByDescending { scores.getValue(it.art) }
        // Rotate the hero among the best related mixes, preserving the selected mood.
        val matches = sorted.count { scores.getValue(it.art) > 0 }.coerceIn(1, 3)
        val hero = sorted[if (mood == "Semua") round % matches else 0]
        return listOf(hero) + sorted.filterNot { it === hero }
    }
}

internal data class Picks(val mix: Mix, val starter: Boolean, val songs: List<Song>)

internal fun choosePicks(known: List<Song>, online: List<Song>, selected: List<Mix>,
    previous: List<Song>, seed: Int): List<Song> {
    val random = Random(seed)
    val skip = (previous + known.take(12)).map { it.identity() }.toSet()
    val favored = known.take(8).map { it.artist.lowercase() }.toSet()
    val local = selected.flatMap { it.songs }.shuffled(random)
        .prefer { it.artist.lowercase() in favored }
    val web = online.shuffled(random).prefer { it.artist.lowercase() in favored }
    val candidates = (web.take(4) + local.take(6) + web.drop(4) + local.drop(6)).distinctBy { it.identity() }
        .distinctBy { it.key }.prefer { it.identity() !in skip }
    val fresh = candidates.filterNot { it.identity() in skip }
    // Lead with different performers and covers. Keep more songs behind them for scrolling.
    val diverse = fresh.distinctBy { it.artist.lowercase() }.distinctBy { it.artwork.ifBlank { it.key } }
    return (diverse + candidates).distinctBy { it.key }.take(9)
}

@Composable
internal fun rememberPicks(search: SongSearch, library: Library, mood: String, selected: List<Mix>, ranked: List<Song>, domestic: List<Song>): Picks {
    val feed = search.feed
    val view = LocalView.current
    LaunchedEffect(feed, view) {
        while (isActive) {
            if (view.isShown && view.hasWindowFocus()) feed.refreshIfStale()
            delay(60_000)
        }
    }
    val seed = feed.recommendationRound
    val trending = remember(domestic, seed, mood) {
        if (mood == "Semua") domestic.take(24).shuffled(Random(seed)).take(6) else emptyList()
    }
    val artists = remember(ranked) {
        ranked.asSequence().filterNot { it.isLocal }.map { it.artist }.filter { it.isNotBlank() }.distinct().take(6).toList()
    }
    val artist = artists.takeIf { it.isNotEmpty() }?.let { it[Math.floorMod(seed, it.size)] }
    val genre = mapOf("Santai" to "akustik santai", "Semangat" to "pop rock", "Fokus" to "instrumental",
        "Galau" to "pop galau")[mood] ?: listOf("pop", "indie", "R&B", "akustik", "alternatif")[seed % 5]
    val topic = "lagu $genre Indonesia terbaru"
    val saver = library.dataSaver
    val online = key(seed, artist, topic, saver) {
        produceState(emptyList<Song>(), search) {
            if (saver) return@produceState
            delay(550)
            val discovery = async { feed.query(search, topic) }
            val related = artist?.let { name ->
                feed.query(search, name).filter { it.artist.equals(name, ignoreCase = true) }
            }.orEmpty()
            value = related
            value = related + discovery.await()
        }
    }
    // Only a new home session, taste, or chart can change the personal playlist.
    val mix = remember(ranked, feed.round, domestic, mood, library.available.until) {
        val charts = if (mood == "Semua") domestic.take(24) else emptyList()
        library.filtered(personalMix(ranked, charts, feed.round.toLong()))
    }
    val picks = remember(mix, ranked, seed, mood, online.value, trending, library.available.until) {
        Picks(mix, ranked.isEmpty(),
            choosePicks(ranked, online.value + trending, selected, feed.previous, seed).filter(library.available::allowed))
    }
    SideEffect { feed.note(picks.songs) }
    return picks
}

@Composable
internal fun Recommendations(songs: List<Song>, playback: Playback, refresh: () -> Unit) {
    Row(Modifier.fillMaxWidth().padding(start = inset, end = 10.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Label("Rekomendasi", 22, Heavy, modifier = Modifier.weight(1f))
        Row(Modifier.height(44.dp).clip(CircleShape).clickable(onClick = refresh)
            .padding(horizontal = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            Glyph(R.drawable.ic_refresh, "Segarkan rekomendasi", 18, Accent)
            Spacer(Modifier.width(6.dp))
            Label("Ganti lagu", 13, Bold, Accent)
        }
    }
    Spacer(Modifier.height(4.dp))
    key(songs.firstOrNull()?.key) {
        LazyRow(contentPadding = PaddingValues(horizontal = inset),
            horizontalArrangement = Arrangement.spacedBy(13.dp)) {
            itemsIndexed(songs) { _, song ->
                Column(Modifier.width(142.dp).clip(RoundedCornerShape(13.dp))
                    .clickable { playback.playRadio(song) }) {
                    Box(Modifier.size(142.dp).clip(RoundedCornerShape(15.dp))) {
                        if (song.videoId.isNotBlank() || song.artwork.startsWith("https://")) SongCover(song, Modifier.matchParentSize())
                        else Cover(song.artwork, Modifier.matchParentSize())
                        Box(Modifier.align(Alignment.BottomEnd).padding(9.dp).size(32.dp)
                            .clip(CircleShape).background(Color.Black.copy(.72f)), Alignment.Center) {
                            Glyph(R.drawable.ic_play_arrow, "Putar ${song.title}", 22)
                        }
                    }
                    Spacer(Modifier.height(7.dp))
                    Label(song.title, 15, Bold)
                    Label(song.artist.artistName(), 13, color = Grey)
                }
            }
        }
    }
    Spacer(Modifier.height(16.dp))
}
