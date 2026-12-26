package id.brekay.music

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private fun Song.performer() = artist.removeSuffix(" - Topic").trim().lowercase()
    .substringBefore(" feat. ").substringBefore(" ft. ").substringBefore(", ")

internal fun relatedQueue(seed: Song, catalog: List<Song>, library: Library?): List<Song> {
    val artist = seed.performer()
    val familiar = library?.let { it.favorites + it.recent }.orEmpty()
    val saved = library?.shelf?.lists.orEmpty().filter { list ->
        list.songs.any { it.key == seed.key || it.identity() == seed.identity() }
    }.flatMap { it.songs }
    val singles = listOf(viralSongs, megaSongs).filter { tracks ->
        tracks.any { it.identity() == seed.identity() }
    }.flatten()
    val neighbor = mixes.filter { mix ->
        mix.songs.any { it.performer() == artist && artist.isNotBlank() } || seed.artwork == mix.art
    }.flatMap { it.songs } + saved + singles
    val title = cleanTrack(seed.title, seed.artist).title
    fun isSeed(song: Song) = song.key == seed.key ||
        (song.performer() == artist && cleanTrack(song.title, song.artist).title.equals(title, true))
    val sameArtist = (catalog + familiar + neighbor).filter {
        it.performer() == artist && artist.isNotBlank() && !isSeed(it)
    }.distinctBy { it.title.trim().lowercase() }
    val nearbyArtists = neighbor.map { it.performer() }.toSet()
    val related = (neighbor + familiar.filter { it.artist.isNotBlank() && it.performer() != artist &&
        it.performer() in nearbyArtists }).shuffled(kotlin.random.Random(seed.key.hashCode()))
    return (sameArtist.take(4) + related + sameArtist.drop(4))
        .filterNot(::isSeed)
        .distinctBy { it.title.trim().lowercase() to it.performer() }.distinctBy { it.key }.take(15)
}

internal suspend fun findRelated(seed: Song, source: MusicSource): List<Song> = withContext(Dispatchers.IO) {
    try {
        source.search(seed.performer()).filter { it.seconds == 0L || it.seconds in 45..900 }
    } catch (e: CancellationException) { throw e }
    catch (_: Exception) { emptyList() }
}
