package id.brekay.music

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import androidx.compose.runtime.*

data class Playlist(
    val id: String,
    val title: String,
    val owner: String,
    val artwork: String,
    val count: Long = -1,
)

class SongSearch(val source: MusicSource) {
    var filter by mutableStateOf("Semua")
    var query by mutableStateOf("")
        private set
    var songs by mutableStateOf(emptyList<Song>())
        private set
    var playlists by mutableStateOf(emptyList<Playlist>())
        private set
    var episodes by mutableStateOf(emptyList<PodcastEpisode>())
        private set
    var episodeError by mutableStateOf(false)
        private set
    var busy by mutableStateOf(false)
        private set
    var songsFailed by mutableStateOf(false)
        private set
    var playlistsFailed by mutableStateOf(false)
        private set
    val failed get() = !busy && (songsFailed || playlistsFailed || episodeError) && songs.isEmpty() && playlists.isEmpty() && episodes.isEmpty()
    private var generation = 0

    fun edit(value: String) {
        generation++
        query = value.take(180)
        if (query.isBlank()) filter = "Semua"
        songs = emptyList()
        playlists = emptyList()
        episodes = emptyList()
        episodeError = false
        busy = query.isNotBlank()
        songsFailed = false
        playlistsFailed = false
    }

    private suspend fun <T> lookup(request: () -> List<T>): List<T>? = try {
        withContext(Dispatchers.IO) { request() }
    } catch (cancel: CancellationException) {
        throw cancel
    } catch (_: Exception) { null }

    internal val feed = HomeFeed()

    internal suspend fun discover(query: String) = lookup { source.search(query) }.orEmpty()

    suspend fun submit(value: String) = coroutineScope {
        if (value.isBlank() || query != value) return@coroutineScope
        val current = ++generation
        busy = true
        songsFailed = false
        playlistsFailed = false
        val tracks = async {
            val list = lookup { source.search(value.trim()) }
            if (generation == current) {
                songs = list.orEmpty()
                songsFailed = list == null
            }
        }
        val lists = async {
            val list = lookup { source.searchPlaylists(value.trim()) }
            if (generation == current) {
                playlists = list.orEmpty()
                playlistsFailed = list == null
            }
        }
        val spoken = async {
            val provider = source as? PodcastSource ?: return@async
            val query = if ("podcast" in value.lowercase()) value.trim() else "podcast ${value.trim()}"
            val found = lookup { provider.episodes(query) }
            if (generation == current) {
                episodes = found.orEmpty().distinctBy { it.song.videoId }.take(20)
                episodeError = found == null
            }
        }
        tracks.await()
        lists.await()
        spoken.await()
        if (generation == current) busy = false
    }
}
