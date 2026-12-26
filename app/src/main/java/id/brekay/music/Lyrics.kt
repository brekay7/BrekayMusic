package id.brekay.music

import android.util.LruCache
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.CancellationException
import okhttp3.HttpUrl
import java.io.IOException
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.TimeUnit
import kotlin.math.abs

internal data class LyricLine(val timeMs: Long?, val text: String)
internal data class Lyrics(val lines: List<LyricLine>, val instrumental: Boolean = false, val source: String = "LRCLIB") {
    val timed get() = lines.firstOrNull()?.timeMs != null

    fun activeLine(position: Long): Int {
        if (!timed) return -1
        val result = lines.binarySearchBy(position) { it.timeMs }
        return if (result >= 0) result else -result - 2
    }
}

private val stamp = Regex("""\[(\d{1,3}):([0-5]\d)(?:[.:](\d{1,3}))?]""")
private val adjustment = Regex("""\[offset:\s*([+-]?\d+)]""", RegexOption.IGNORE_CASE)

internal fun parseLyrics(synced: String, plain: String): Lyrics {
    val offset = adjustment.find(synced)?.groupValues?.get(1)?.toLongOrNull() ?: 0L
    val timed = mutableListOf<LyricLine>()
    for (row in synced.lineSequence()) {
        val text = stamp.replace(row, "").trim()
        if (text.isEmpty()) continue
        for (match in stamp.findAll(row)) {
            val (minutes, seconds, fraction) = match.destructured
            val time = minutes.toLong() * 60_000 + seconds.toLong() * 1_000 + fraction.padEnd(3, '0').toLong()
            timed.add(LyricLine((time - offset).coerceAtLeast(0), text))
        }
    }
    if (timed.isNotEmpty()) {
        // Some files place two vocals at the same timestamp.
        val grouped = timed.sortedBy { it.timeMs }.groupBy { it.timeMs }
        return Lyrics(grouped.map { (time, rows) ->
            LyricLine(time, rows.distinctBy { it.text }.joinToString("\n") { it.text })
        })
    }
    return Lyrics(plain.lines().map { it.trim() }.filter { it.isNotEmpty() }.map { LyricLine(null, it) })
}

internal fun String.normalized() = java.text.Normalizer.normalize(lowercase(), java.text.Normalizer.Form.NFD)
    .replace(Regex("""[^\p{L}\p{N}]+"""), "")
private fun JSONObject.textOrEmpty(key: String) = if (isNull(key)) "" else optString(key)

private val trimTags = Regex(
    """(?i)\s*[\[(]\s*(?:official\b|video klip\b|music video\b|lyrics?\b|lirik\b|audio\b|hd\b|4k\b|visuali[sz]er\b|feat\.?|ft\.?)[^)\]]*[\])]""")
private val extra = Regex("""(?i)\s*(?:\||\s[-–—]\s|\s)\s*(?:official (?:music|audio|video|lyric)|lirik lagu|lyric video|video klip|feat\.?\s|ft\.\s).*$""")
private val contributors = Regex("""(?i)\s+(?:feat\.?|ft\.?|featuring|x|&|dan)\s+|,\s*""")
private val separator = Regex("""\s+[-–—]\s+""")
internal fun String.primary() = contributors.split(this, limit = 2).first().trim()
private val channelSuffix = Regex("""(?i)(?:\s*-\s*Topic|\s*VEVO|\s+Official)$""")
internal fun String.artistName() = replace(channelSuffix, "").trim()

internal data class TrackInfo(val title: String, val artist: String)

internal fun cleanTrack(title: String, artist: String): TrackInfo {
    val singer = artist.artistName()
    val name = title.replace(trimTags, "").replace(extra, "").trim()
    val parts = separator.split(name, limit = 2)
    val track = if (parts.size == 2) {
        when (singer.primary().normalized()) {
            parts.first().primary().normalized() -> parts.last()
            parts.last().primary().normalized() -> parts.first()
            else -> name
        }
    } else name
    return TrackInfo(track.trim(), singer)
}

internal fun selectLyrics(song: Song, seconds: Long, response: JSONArray): Lyrics? {
    val target = cleanTrack(song.title, song.artist)
    val title = target.title.normalized()
    val artist = target.artist.normalized()
    if (title.isEmpty() || artist.isEmpty()) return null
    val candidates = (0 until response.length()).mapNotNull { response.optJSONObject(it) }.filter {
        val track = cleanTrack(it.optString("trackName"), it.optString("artistName"))
        track.title.normalized() == title && (track.artist.normalized() == artist ||
            target.artist.primary().normalized() == track.artist.primary().normalized())
    }
    fun distance(row: JSONObject) = if (seconds <= 0) 0.0 else abs(row.optDouble("duration", 0.0) - seconds)
    val ordered = candidates.sortedBy {
        distance(it) + (if (it.textOrEmpty("syncedLyrics").isBlank()) 3.0 else 0.0) +
            (if (it.optString("artistName").normalized() == artist) 0.0 else 1.0)
    }
    for (entry in ordered) {
        if (entry.optBoolean("instrumental")) return Lyrics(emptyList(), instrumental = true)
        val lyrics = parseLyrics(entry.textOrEmpty("syncedLyrics"), entry.textOrEmpty("plainLyrics"))
        if (lyrics.lines.isEmpty()) continue
        if (distance(entry) > 5) return Lyrics(lyrics.lines.map { it.copy(timeMs = null) })
        return lyrics
    }
    return null
}

internal object LyricsCatalog {
    private val cache = LruCache<Pair<String, Long>, Lyrics>(24)
    private val http = client.newBuilder().callTimeout(6, TimeUnit.SECONDS).build()

    private fun read(url: HttpUrl): String? {
        val request = Request.Builder().url(url)
            .header("User-Agent", "Brekay Music v${BuildConfig.VERSION_NAME} (Android)").build()
        return http.newCall(request).execute().use { response ->
            if (response.code == 404) return@use null
            if (!response.isSuccessful) throw IOException("Lyrics HTTP ${response.code}")
            response.body?.string()
        }
    }

    suspend fun fetch(song: Song, seconds: Long): Lyrics? = withContext(Dispatchers.IO) {
        val key = song.key to seconds
        cache.get(key)?.let { return@withContext it }
        val result = lookup(song, seconds, ::read)
        result?.also { cache.put(key, it) }
    }

    internal suspend fun lookup(song: Song, seconds: Long, get: (HttpUrl) -> String?): Lyrics? {
        var failure: Exception? = null
        suspend fun <T> attempt(request: () -> T?): T? {
            currentCoroutineContext().ensureActive()
            return try { request() }
            catch (cancel: CancellationException) { throw cancel }
            catch (e: Exception) { failure = e; null }
        }

        val track = cleanTrack(song.title, song.artist)
        val names = mutableListOf(track)
        // A public playlist may provide the record label as uploader instead of the performer.
        val pair = separator.split(track.title, limit = 2)
        if (pair.size == 2 && track.artist.contains(Regex("""(?i)records?|musica studios|label|productions?|entertainment|music indonesia"""))) {
            names.add(0, TrackInfo(pair.last(), pair.first()))
        }
        val catalog = "https://lrclib.net/api/search".toHttpUrl()
        var fallback: Lyrics? = null
        for ((title, artist) in names) {
            if (title.isBlank() || artist.isBlank()) continue
            val target = song.copy(title = title, artist = artist)
            val urls = listOf(
                catalog.newBuilder().addQueryParameter("track_name", title)
                    .addQueryParameter("artist_name", artist).build(),
                catalog.newBuilder().addQueryParameter("q", "$title ${artist.primary()}").build()
            )
            for (url in urls) {
                val found = attempt { get(url)?.let { selectLyrics(target, seconds, JSONArray(it)) } } ?: continue
                if (found.timed || found.instrumental) return found
                if (fallback == null) fallback = found
            }
            if (fallback != null) return fallback
        }
        val (title, artist) = names.first()
        if (artist.isNotBlank() && title.isNotBlank()) {
            val url = "https://api.lyrics.ovh/v1/".toHttpUrl().newBuilder()
                .addPathSegment(artist.primary()).addPathSegment(title).build()
            val text = attempt { get(url)?.let { JSONObject(it).textOrEmpty("lyrics") } }
            if (!text.isNullOrBlank()) {
                val body = text.replace(Regex("""(?i)^Paroles de la chanson [^\n]*\n"""), "").trim()
                if (body.isNotBlank()) return parseLyrics("", body).copy(source = "lyrics.ovh")
            }
        }
        failure?.let { throw it }
        return null
    }
}
