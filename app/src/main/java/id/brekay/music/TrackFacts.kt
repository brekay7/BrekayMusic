package id.brekay.music

import android.content.res.Resources
import android.util.LruCache
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale
import java.util.concurrent.TimeUnit
import kotlin.math.abs

internal data class SongFact(val story: String, val trackId: Long, val singleId: Long = 0,
    val source: String = "Apple Music")
private data class Release(val id: Long, val album: String, val date: LocalDate?,
    val number: Int, val count: Int, val genre: String) {
    val single get() = album.endsWith(" - Single", ignoreCase = true)
    val ep get() = album.endsWith(" - EP", ignoreCase = true)
}

private val alternateVersion = Regex("""(?i)\b(?:live|remix|karaoke|slowed|sped up|tribute|acoustic)\b""")
private val dateStyle = DateTimeFormatter.ofPattern("d MMMM uuuu", Locale.forLanguageTag("id-ID"))
private fun TrackInfo.normalizedCredit() = TrackInfo(title.creditKey(), artist.creditKey())
private fun compatibleLength(target: Long, actual: Long) =
    target <= 0 || actual <= 0 || abs(target - actual) <= 12

// The date belongs to this catalog entry. A reissue need not match a song's original release.
internal fun selectSongFact(target: TrackInfo, seconds: Long, results: JSONArray): SongFact? {
    val key = target.normalizedCredit()
    if (key.artist.isEmpty() || key.title.isEmpty()) return null
    val releases = (0 until results.length()).mapNotNull { index ->
        val row = results.optJSONObject(index) ?: return@mapNotNull null
        val credit = cleanTrack(row.optString("trackName"), row.optString("artistName"))
        val id = row.optLong("trackId")
        val album = row.optString("collectionName").trim()
        if (id <= 0 || album.isBlank() || album == "null" || album.length > 150 ||
            credit.normalizedCredit() != key || !compatibleLength(seconds, row.optLong("trackTimeMillis") / 1000))
            return@mapNotNull null
        if (alternateVersion.findAll(album).any { !key.title.contains(it.value, ignoreCase = true) })
            return@mapNotNull null
        val date = runCatching { LocalDate.parse(row.optString("releaseDate").take(10)) }.getOrNull()
        val number = if (row.optInt("discCount", 1) == 1) row.optInt("trackNumber") else 0
        Release(id, album, date, number, row.optInt("trackCount"), row.optString("primaryGenreName"))
    }
    val single = releases.firstOrNull { it.single && it.date != null }
    val album = releases.firstOrNull { !it.single }
    val row = album ?: single ?: releases.firstOrNull() ?: return null
    val date = row.date?.format(dateStyle)
    val record = when {
        row.ep -> "EP “${row.album.dropLast(" - EP".length)}”"
        row.single -> "singel “${row.album.dropLast(" - Single".length)}”"
        else -> "album “${row.album}”"
    }
    if (album != null && single?.date != null && album.date != null && album.date > single.date) {
        return SongFact("Singel ini dirilis pada ${single.date.format(dateStyle)}. " +
            "Versi di $record menyusul pada $date.", album.id, single.id)
    }
    val place = when {
        row.single && row.count <= 1 -> "${target.artist} merilis lagu ini sebagai singel"
        row.count <= 1 || row.number !in 1..row.count -> "Lagu ini masuk dalam $record"
        row.number == 1 -> "Lagu ini membuka $record yang berisi ${row.count} lagu"
        row.number == row.count -> "Lagu ini menutup $record, tepat di urutan ke-${row.count}"
        else -> "Lagu ini menempati urutan ke-${row.number} dari ${row.count} lagu di $record"
    }
    val extra = when {
        date != null && row.single && row.count <= 1 -> " pada $date."
        date != null -> ". Apple Music mencatat tanggal rilisnya pada $date."
        row.genre.isNotBlank() && row.genre != "null" -> ". Apple Music mencatatnya dalam genre ${row.genre}."
        else -> "."
    }
    return SongFact(place + extra, row.id)
}

internal object FactCatalog {
    private val http by lazy { client.newBuilder().callTimeout(7, TimeUnit.SECONDS).build() }
    private val cache = LruCache<Pair<TrackInfo, Long>, SongFact>(48)
    private var notes: Map<TrackInfo, Pair<Long, SongFact>>? = null

    @Synchronized
    private fun bundled(resources: Resources): Map<TrackInfo, Pair<Long, SongFact>> {
        notes?.let { return it }
        val rows = resources.openRawResource(R.raw.song_facts).bufferedReader().use { JSONArray(it.readText()) }
        return (0 until rows.length()).associate { index ->
            val note = rows.getJSONObject(index)
            val credit = cleanTrack(note.getString("title"), note.getString("artist")).normalizedCredit()
            credit to (note.getLong("seconds") to SongFact(note.getString("story"), note.getLong("id"),
                note.optLong("singleId"), note.optString("source", "Apple Music")))
        }.also { notes = it }
    }

    suspend fun fetch(resources: Resources, song: Song, seconds: Long): SongFact? = withContext(Dispatchers.IO) {
        val target = cleanTrack(song.title, song.artist)
        val key = target.normalizedCredit()
        if (key.title.isEmpty() || key.artist.isEmpty()) return@withContext null
        bundled(resources)[key]?.let { (length, fact) ->
            if (compatibleLength(seconds, length)) return@withContext fact
        }
        if (song.isLocal) return@withContext null
        val cacheKey = key to seconds
        cache.get(cacheKey)?.let { return@withContext it }
        currentCoroutineContext().ensureActive()
        val url = "https://itunes.apple.com/search".toHttpUrl().newBuilder()
            .addQueryParameter("term", "${target.artist} ${target.title}")
            .addQueryParameter("media", "music").addQueryParameter("entity", "song")
            .addQueryParameter("country", "ID").addQueryParameter("limit", "12").build()
        val request = Request.Builder().url(url).header("User-Agent", "BrekayMusic/${BuildConfig.VERSION_NAME} (Android)").build()
        val rows = http.newCall(request).execute().use { response ->
            if (!response.isSuccessful) throw IOException("Catalog HTTP ${response.code}")
            JSONObject(response.body?.string().orEmpty()).getJSONArray("results")
        }
        selectSongFact(target, seconds, rows)?.also { cache.put(cacheKey, it) }
    }
}
