package id.brekay.music

import android.content.SharedPreferences
import androidx.core.content.edit
import org.json.JSONArray
import org.schabi.newpipe.extractor.ServiceList.YouTube
import org.schabi.newpipe.extractor.services.youtube.linkHandler.YoutubeSearchQueryHandlerFactory.VIDEOS
import org.schabi.newpipe.extractor.stream.ContentAvailability
import org.schabi.newpipe.extractor.stream.StreamInfoItem
import org.schabi.newpipe.extractor.stream.StreamType
import java.time.ZoneId
import kotlin.math.pow

internal enum class PodcastGenre(val title: String, val keywords: String) {
    POPULAR("Lagi ramai", "terbaru viral"),
    COMEDY("Komedi", "komedi lucu"),
    HORROR("Horor", "cerita horor"),
    NEWS("Isu terkini", "berita terkini"),
    BUSINESS("Bisnis", "bisnis keuangan"),
    SPORT("Olahraga", "olahraga"),
    TECH("Teknologi", "teknologi"),
    HEALTH("Kesehatan", "kesehatan")
}

data class PodcastEpisode(val song: Song, val views: Long, val published: Long)

private val episodeID = Regex("[a-zA-Z0-9_-]{11}")
private const val DAY = 86_400_000L

// A separate metadata contract keeps podcast episodes out of music-only search results.
interface PodcastSource {
    fun episodes(query: String): List<PodcastEpisode> {
        val search = YouTube.getSearchExtractor(query, listOf(VIDEOS), "")
        search.fetchPage()
        return search.initialPage.items.filterIsInstance<StreamInfoItem>().mapNotNull { it.toEpisode() }
    }
}

internal fun StreamInfoItem.toEpisode(minDuration: Long = 480, fromChannel: String = "", channelName: String = ""): PodcastEpisode? {
    val channel = channelFrom(uploaderUrl)
    if (fromChannel.isNotBlank() && channel.isNotBlank() && fromChannel != channel) return null
    val owner = uploaderName.orEmpty().ifBlank { channelName }
    if (isShortFormContent || duration < minDuration || streamType != StreamType.VIDEO_STREAM ||
        contentAvailability !in listOf(ContentAvailability.AVAILABLE, ContentAvailability.UNKNOWN)) return null
    val id = url.substringAfter("watch?v=", "").substringBefore('&').takeIf(episodeID::matches) ?: return null
    if (name.isBlank() || owner.isBlank()) return null
    val cover = thumbnails.filter { it.url.startsWith("https://") }.maxByOrNull { it.width }?.url
        ?: "https://i.ytimg.com/vi/$id/hqdefault.jpg"
    return PodcastEpisode(Song(name.trim(), owner.trim(), cover, id, duration, podcast = true, channelId = channel.ifBlank { fromChannel }),
        viewCount, uploadDate?.instant?.toEpochMilli() ?: 0L)
}

// A popularity estimate for Indonesian search results. It isn't an official YouTube chart.
internal fun rankEpisodes(items: List<PodcastEpisode>, now: Long, limit: Int = 20): List<PodcastEpisode> {
    return items.asSequence()
        .filter { it.published == 0L || now - it.published in 0..30 * DAY }
        .distinctBy { it.song.videoId }
        .sortedByDescending {
            val days = if (it.published == 0L) 30.0 else (now - it.published).toDouble() / DAY
            it.views.coerceAtLeast(1L) / (1.0 + days).pow(1.25)
        }.take(limit).toList()
}

internal data class PodcastFeed(val episodes: List<PodcastEpisode>, val stale: Boolean = false)

internal class PodcastStore(private val prefs: SharedPreferences, private val source: PodcastSource) {
    fun cached(genre: PodcastGenre, now: Long): PodcastFeed? {
        val age = now - prefs.getLong("date_${genre.name}", 0)
        if (age !in 0..7 * DAY) return null
        val list = runCatching {
            val rows = JSONArray(prefs.getString(genre.name, "[]"))
            List(rows.length()) { index ->
                val row = rows.getJSONArray(index)
                PodcastEpisode(Song.decode(row.getString(0)).copy(podcast = true), row.getLong(1), row.getLong(2))
            }
        }.getOrNull()?.takeIf { it.isNotEmpty() } ?: return null
        return PodcastFeed(list, stale = age >= 3 * 3_600_000L)
    }

    fun refresh(genre: PodcastGenre, now: Long): PodcastFeed? {
        val since = java.time.Instant.ofEpochMilli(now).atZone(ZoneId.of("Asia/Jakarta")).toLocalDate().minusDays(30)
        val found = source.episodes("podcast Indonesia ${genre.keywords} after:$since")
        val episodes = rankEpisodes(found, now).ifEmpty {
            rankEpisodes(source.episodes("podcast Indonesia ${genre.keywords}"), now)
        }
        if (episodes.isEmpty()) return null
        val data = JSONArray()
        episodes.forEach { data.put(JSONArray().put(it.song.encode()).put(it.views).put(it.published)) }
        prefs.edit {
            putString(genre.name, data.toString())
            putLong("date_${genre.name}", now)
        }
        return PodcastFeed(episodes)
    }
}
