package id.brekay.music

import android.content.SharedPreferences
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.content.edit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.TimeUnit

internal object IndonesiaChart {
    const val title = "Trending Indonesia"
    const val key = "ID"
    const val url = "https://rss.marketingtools.apple.com/api/v2/id/music/most-played/50/songs.json"

    fun parse(body: String): List<Song> {
        val feed = JSONObject(body).getJSONObject("feed")
        require(feed.getString("country") == "id")
        val tracks = feed.getJSONArray("results")
        return (0 until tracks.length()).mapNotNull { index ->
            val row = tracks.optJSONObject(index) ?: return@mapNotNull null
            val artist = row.optString("artistName")
            val title = row.optString("name")
            if (artist.isBlank() || title.isBlank()) return@mapNotNull null
            val image = row.optString("artworkUrl100").replace("100x100bb", "1080x1080bb")
                .takeIf { it.startsWith("https://") && ".mzstatic.com/" in it }.orEmpty()
            Song(title.trim(), artist.trim(), image, seconds = row.optLong("duration") / 1000)
        }.distinctBy { it.identity() }.take(50)
    }
}

internal data class Ranking(val tracks: List<Song>, val cached: Boolean = false)

internal class ChartStore(private val prefs: SharedPreferences,
    private val fetch: () -> String = {
        client.newBuilder().callTimeout(12, TimeUnit.SECONDS).build()
            .newCall(Request.Builder().url(IndonesiaChart.url).build()).execute().use {
                check(it.isSuccessful)
                requireNotNull(it.body).string()
            }
    }) {
    fun read(online: Boolean, now: Long = System.currentTimeMillis()): Ranking {
        val key = IndonesiaChart.key
        val age = now - prefs.getLong("date$key", 0)
        val saved = if (age in 0..48 * 3600000L) runCatching {
            val data = JSONArray(prefs.getString(key, "[]"))
            List(data.length()) { Song.decode(data.getString(it)) }
        }.getOrDefault(emptyList()) else emptyList()
        if (saved.isNotEmpty() && age < 3 * 3600000L) return Ranking(saved)
        if (online) {
            val songs = runCatching { IndonesiaChart.parse(fetch()) }.getOrNull()
            if (!songs.isNullOrEmpty()) {
                prefs.edit { putLong("date$key", now); putString(key, JSONArray(songs.map(Song::encode)).toString()) }
                return Ranking(songs)
            }
        }
        return Ranking(saved, true)
    }
}

@Composable
internal fun rememberIndonesiaChart(search: SongSearch, saver: Boolean): Ranking? {
    val context = LocalContext.current.applicationContext
    var ranking by remember(search) { mutableStateOf<Ranking?>(null) }
    LaunchedEffect(search, search.feed.round, saver) {
        if (search.source !is YoutubeMusicSource) return@LaunchedEffect
        ranking = withContext(Dispatchers.IO) {
            ChartStore(context.getSharedPreferences("charts", 0)).read(!saver)
        }
    }
    return ranking
}

@Composable
internal fun ChartRow(ranking: Ranking, playback: Playback, open: (Mix) -> Unit) {
    val tracks = ranking.tracks
    if (tracks.isEmpty()) return
    Heading(IndonesiaChart.title) { open(Mix(IndonesiaChart.title, "chart:${IndonesiaChart.key}", tracks)) }
    Label(if (ranking.cached) "Apple Music  ·  Terakhir tersimpan" else "Apple Music  ·  Top ${tracks.size}",
        12, color = Grey, modifier = Modifier.padding(start = inset, bottom = 8.dp))
    LazyRow(contentPadding = PaddingValues(horizontal = inset), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        items((minOf(tracks.size, 15) + 2) / 3) { page ->
            Column(Modifier.fillParentMaxWidth(.86f)) {
                for (index in page * 3 until minOf(page * 3 + 3, tracks.size)) {
                    val song = tracks[index]
                    Row(Modifier.fillMaxWidth().clickable { playback.play(tracks, index) }.padding(vertical = 5.dp),
                        verticalAlignment = Alignment.CenterVertically) {
                        Label((index + 1).toString(), 14, Heavy, Accent, Modifier.width(28.dp))
                        SongCover(song, Modifier.size(48.dp).clip(RoundedCornerShape(8.dp)))
                        Spacer(Modifier.width(12.dp))
                        SongTitle(song, Modifier.weight(1f))
                    }
                }
            }
        }
    }
    Spacer(Modifier.height(12.dp))
}
