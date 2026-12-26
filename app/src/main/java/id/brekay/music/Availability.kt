package id.brekay.music

import android.content.SharedPreferences
import androidx.compose.runtime.*
import androidx.core.content.edit
import java.io.IOException

internal class NoRecording : IOException("No matching playable recording")

// The legacy catalog entry had no video id. Keep offline copies and actual search hits.
internal fun Song.retired() = !isLocal && videoId.isBlank() && title.equals("Status Palsu", true) &&
    artist.lowercase() in setOf("vidi", "vidi aldiano")

internal class Availability(private val prefs: SharedPreferences) {
    private val initial = prefs.getStringSet("unavailable", emptySet()).orEmpty().mapNotNull {
        val end = it.substringBefore(':').toLongOrNull() ?: return@mapNotNull null
        if (end > System.currentTimeMillis()) it.substringAfter(':') to end else null
    }.toMap()
    var until by mutableStateOf(initial)
        private set
    @Synchronized fun missing(song: Song) {
        if (song.isLocal || song.podcast) return
        val now = System.currentTimeMillis()
        val updated = (until.filterValues { it > now } + (song.key to now + 86_400_000L))
            .entries.sortedByDescending { it.value }.take(150).associate { it.key to it.value }
        until = updated
        prefs.edit { putStringSet("unavailable", updated.map { "${it.value}:${it.key}" }.toSet()) }
    }
    fun allowed(song: Song) = !song.retired() && (until[song.key] ?: 0L) <= System.currentTimeMillis()
}

internal fun Library.filtered(mix: Mix): Mix {
    val tracks = mix.songs.filter { available.allowed(it) || downloadsByKey.containsKey(it.key) }
    if (tracks.size == mix.songs.size) return mix
    val reserve = if (mix.art == "jawa") jawaMix(emptyList(), 0, 0).songs
        else mixes.firstOrNull { it.art == mix.art }?.songs.orEmpty()
    return mix.copy(songs = (tracks + reserve.filter { available.allowed(it) })
        .distinctBy { it.identity() }.take(mix.songs.size))
}

internal fun Library.visibleEntry(entry: SavedPlaylist): SavedPlaylist {
    if (!entry.id.startsWith("mix:")) return entry
    val songs = entry.songs.filter { available.allowed(it) || downloadsByKey.containsKey(it.key) }
    return if (songs.size == entry.songs.size) entry else entry.copy(songs = songs)
}
