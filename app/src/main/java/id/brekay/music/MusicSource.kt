package id.brekay.music

import okhttp3.OkHttpClient
import okhttp3.RequestBody.Companion.toRequestBody
import org.schabi.newpipe.extractor.NewPipe
import org.schabi.newpipe.extractor.playlist.PlaylistInfoItem
import org.schabi.newpipe.extractor.services.youtube.linkHandler.YoutubeSearchQueryHandlerFactory.MUSIC_PLAYLISTS
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import org.schabi.newpipe.extractor.ServiceList.YouTube
import org.schabi.newpipe.extractor.downloader.Downloader
import org.schabi.newpipe.extractor.downloader.Request
import org.schabi.newpipe.extractor.downloader.Response
import org.schabi.newpipe.extractor.localization.ContentCountry
import org.schabi.newpipe.extractor.localization.Localization
import org.schabi.newpipe.extractor.services.youtube.linkHandler.YoutubeSearchQueryHandlerFactory.MUSIC_SONGS
import org.schabi.newpipe.extractor.stream.AudioTrackType
import org.schabi.newpipe.extractor.stream.DeliveryMethod
import org.schabi.newpipe.extractor.stream.StreamInfoItem
import org.schabi.newpipe.extractor.stream.ContentAvailability
import org.schabi.newpipe.extractor.services.youtube.linkHandler.YoutubeSearchQueryHandlerFactory.MUSIC_VIDEOS
import java.io.IOException
import java.util.concurrent.TimeUnit

internal val client = OkHttpClient.Builder()
    .connectTimeout(10, TimeUnit.SECONDS)
    .readTimeout(20, TimeUnit.SECONDS)
    .callTimeout(30, TimeUnit.SECONDS)
    .build()

internal class WebRequests : Downloader() {
    override fun execute(request: Request): Response {
        val builder = okhttp3.Request.Builder().url(request.url())
        for ((key, values) in request.headers()) {
            for (value in values) builder.addHeader(key, value)
        }
        builder.method(request.httpMethod(), request.dataToSend()?.toRequestBody())
        client.newCall(builder.build()).execute().use {
            return Response(it.code, it.message, it.headers.toMultimap(),
                it.body?.string(), it.request.url.toString())
        }
    }
}

internal val localeID = Localization("id", "ID")

interface MusicSource {
    fun search(query: String): List<Song>
    fun searchPlaylists(query: String): List<Playlist>
    suspend fun playlistSongs(id: String): List<Song>
    fun audioStreams(song: Song): List<AudioVariant>
}

class YoutubeMusicSource(downloader: Downloader = WebRequests()) : MusicSource, PodcastSource {
    init {
        NewPipe.init(downloader, localeID, ContentCountry("ID"))
    }

    override fun search(query: String): List<Song> {
        if (query.isBlank()) return emptyList()
        val search = YouTube.getSearchExtractor(query.trim(), listOf(MUSIC_SONGS), "")
        search.fetchPage()
        val page = search.initialPage
        val songs = page.items.filterIsInstance<StreamInfoItem>().mapNotNull { it.toSong() }
            .distinctBy { it.videoId }
        if (songs.isEmpty() && page.errors.isNotEmpty()) throw IOException("Invalid music results")
        return songs
    }

    internal fun jawaVideos(keywords: String, since: String): List<PodcastEpisode> {
        val query = "$keywords after:$since"
        val search = YouTube.getSearchExtractor(query, listOf(
            org.schabi.newpipe.extractor.services.youtube.linkHandler.YoutubeSearchQueryHandlerFactory.VIDEOS), "")
        search.fetchPage()
        val tracks = mutableListOf<PodcastEpisode>()
        var page = search.initialPage
        // Limit discovery to two pages for each topic. Keep page one on a partial outage.
        for (i in 1..2) {
            for (item in page.items.filterIsInstance<StreamInfoItem>()) {
                val song = item.toSong() ?: continue
                if (!jawaCandidate(song) || item.viewCount <= 0L) continue
                val date = item.uploadDate?.instant?.toEpochMilli() ?: continue
                tracks += PodcastEpisode(song, item.viewCount, date)
            }
            if (i == 2 || !page.hasNextPage() || Thread.currentThread().isInterrupted) break
            page = runCatching { search.getPage(page.nextPage) }.getOrNull() ?: break
        }
        return tracks
    }

    internal fun musicVideo(song: Song): String? {
        val target = cleanTrack(song.title, song.artist)
        if (target.artist.isBlank()) return null
        val search = YouTube.getSearchExtractor("${target.artist} ${target.title}", listOf(MUSIC_VIDEOS), "")
        search.fetchPage()
        val videos = search.initialPage.items.filterIsInstance<StreamInfoItem>().mapNotNull { it.toSong() }
            .filterNot { it.title.contains(Regex("(?i)lyrics?|lirik|official audio|karaoke")) }
        return YoutubeMusicSource.matchSong(song.copy(seconds = 0), videos)?.videoId
    }

    private fun StreamInfoItem.toSong(): Song? {
        if (contentAvailability !in listOf(ContentAvailability.AVAILABLE, ContentAvailability.UNKNOWN)
            || name.isBlank() || isShortFormContent) return null
        val videoId = url.substringAfter("watch?v=", "").substringBefore('&')
            .takeIf(videoPattern::matches) ?: return null
        val image = thumbnails.maxByOrNull { it.width }?.url.orEmpty()
        return Song(name, uploaderName.orEmpty().removeSuffix(" - Topic"), image,
            videoId, duration.coerceAtLeast(0))
    }

    override fun searchPlaylists(query: String): List<Playlist> {
        if (query.isBlank()) return emptyList()
        val search = YouTube.getSearchExtractor(query.trim(), listOf(MUSIC_PLAYLISTS), "")
        search.fetchPage()
        val page = search.initialPage
        val playlists = page.items.filterIsInstance<PlaylistInfoItem>().mapNotNull { item ->
            val id = item.url.substringAfter("list=", "").substringBefore('&')
            if (!idPattern.matches(id)) return@mapNotNull null
            Playlist(id, item.name, item.uploaderName.orEmpty(),
                item.thumbnails.maxByOrNull { it.width }?.url.orEmpty(), item.streamCount)
        }.distinctBy { it.id }
        if (playlists.isEmpty() && page.errors.isNotEmpty()) throw IOException("Invalid playlists")
        return playlists
    }

    override suspend fun playlistSongs(id: String): List<Song> {
        require(idPattern.matches(id))
        val extractor = YouTube.getPlaylistExtractor("https://www.youtube.com/playlist?list=$id")
        extractor.fetchPage()
        val tracks = mutableListOf<Song>()
        var page = extractor.initialPage
        val seen = mutableSetOf<String>()
        while (true) {
            page.items.mapNotNullTo(tracks) { it.toSong() }
            if (!page.hasNextPage()) break
            currentCoroutineContext().ensureActive()
            val next = requireNotNull(page.nextPage)
            val key = next.url.orEmpty() + next.id.orEmpty() + next.body?.contentHashCode()
            if (!seen.add(key)) throw IOException("Repeated playlist page")
            page = extractor.getPage(next)
        }
        return tracks
    }

    override fun audioStreams(song: Song): List<AudioVariant> {
        val id = song.videoId.ifBlank {
            matchSong(song, search("${song.title} ${song.artist}"))?.videoId
                ?: throw IOException("No matching song")
        }
        require(videoPattern.matches(id))
        val extractor = YouTube.getStreamExtractor("https://music.youtube.com/watch?v=$id")
        extractor.fetchPage()
        val streams = extractor.audioStreams.filter {
            it.isUrl && it.content.startsWith("https://") &&
                it.deliveryMethod == DeliveryMethod.PROGRESSIVE_HTTP
        }
        val original = streams.filter {
            it.audioTrackType == null || it.audioTrackType == AudioTrackType.ORIGINAL
        }.ifEmpty { streams }
        return original.map { audio ->
            val rate = when {
                audio.averageBitrate > 1000 -> audio.averageBitrate / 1000
                audio.averageBitrate > 0 -> audio.averageBitrate
                else -> audio.bitrate / 1000
            }
            AudioVariant(audio.content, rate, audio.itag)
        }
    }

    companion object {
        private val idPattern = Regex("[a-zA-Z0-9_-]{2,160}")
        private val videoPattern = Regex("[a-zA-Z0-9_-]{11}")
        // Compare the credits, not the channel decoration. Keep remixes, covers and live
        // recordings distinct even when their titles start with the same words.
        internal fun matchingSongs(target: Song, results: List<Song>): List<Song> {
            val wanted = cleanTrack(target.title, target.artist)
            val title = wanted.title.normalized()
            val artist = wanted.artist.normalized()
            val lead = wanted.artist.primary().normalized()
            if (title.isEmpty() || artist.isEmpty()) return emptyList()
            return results.mapNotNull { item ->
                val track = cleanTrack(item.title, item.artist)
                if (track.title.normalized() != title) return@mapNotNull null
                val exact = track.artist.normalized() == artist
                if (!exact && (lead.isEmpty() || track.artist.primary().normalized() != lead)) return@mapNotNull null
                if (target.seconds > 0 && item.seconds > 0 &&
                    kotlin.math.abs(target.seconds - item.seconds) > 12) return@mapNotNull null
                val score = (if (exact) 4 else 0) + (if (item.title == target.title) 2 else 0) +
                    (if (item.seconds == target.seconds) 1 else 0)
                item to score
            }.sortedByDescending { it.second }.map { it.first }
        }

        fun matchSong(target: Song, results: List<Song>): Song? =
            matchingSongs(target, results).firstOrNull()
    }
}
