package id.brekay.music

import kotlin.random.Random

private val dailyPools by lazy {
    val tracks = mixes.associate { it.art to it.songs }
    fun pool(vararg keys: String) = keys.flatMap(tracks::getValue).distinctBy { it.identity() }
    listOf(
        "Indie & akustik" to pool("indie", "pulang"),
        "Pop Indonesia" to pool("pop", "sunyi"),
        "R&B & dream pop" to pool("larut"),
        "Rock alternatif" to pool("riuh"),
        "Dance pop" to pool("dance"),
        "Piano & instrumental" to pool("fokus")
    )
}

internal val viralSongs by lazy { additionalTracks("viral") }
internal val megaSongs by lazy { additionalTracks("mega") }

private fun List<Song>.fifty() = distinctBy { it.identity() }.distinctBy { it.key }.take(50)

// Spread familiar artists across the list, leaving four discovery slots per group.
internal fun dailyMixes(ranked: List<Song>, day: Long): List<Mix> {
    val favorites = ranked.map { it.identity() }.withIndex().associate { it.value to it.index }
    val artists = ranked.take(25).map { it.leadArtist().lowercase() }.toSet()
    return dailyPools.mapIndexed { index, (genre, pool) ->
        val shuffled = pool.shuffled(Random(day * 37 + index))
        val anchors = shuffled.filter { it.artist.lowercase() in artists || it.identity() in favorites }
            .sortedBy { favorites[it.identity()] ?: Int.MAX_VALUE }.distinctBy { it.artist }.take(10)
        val selection = (shuffled - anchors.toSet()).toMutableList()
        anchors.forEachIndexed { position, song -> selection.add(position * 5, song) }
        Mix("Daily Mix ${index + 1}", "daily${index + 1}", selection.fifty(), genre)
    }
}

internal fun hitMixes(domestic: List<Song>, day: Long): List<Mix> {
    val random = Random(day)
    val local = dailyPools.take(2).flatMap { it.second }.shuffled(random)
    val viral = viralSongs.shuffled(random)
    // The chart can be partial or unavailable. Curated titles fill the remaining slots.
    val trending = domestic.take(20).shuffled(random)
    val hot = domestic.take(35) + local
    return listOf(
        Mix("Lagi Viral", "viral", (trending.zip(viral).flatMap { listOf(it.second, it.first) } +
            viral.drop(trending.size)).fifty(), "Pop & tren viral"),
        Mix("Mega Hit Mix", "mega", megaSongs.shuffled(random).fifty(), "Pop internasional"),
        Mix("Hot Hits Indonesia", "hotID", hot.fifty(), "Hit di Indonesia")
    )
}

// Only built-in mix IDs are live. A user playlist called “Daily Mix 1” stays editable.
private val dailyIds = (1..6).map { "mix:daily$it" }.toSet()
internal val SavedPlaylist.isDaily get() = id in dailyIds

internal fun Mix.playlist(day: Long): SavedPlaylist {
    val id = "mix:$art"
    val owner = if (art.startsWith("chart:")) "Apple Music" else category.ifBlank { "Brekay Music" }
    return SavedPlaylist(id, name, owner, art, songs, day.takeIf { id in dailyIds })
}

internal fun dailyForDate(day: Long, ranked: List<Song>, saved: List<SavedPlaylist>): List<Mix> {
    val today = saved.filter { it.isDaily && it.mixDay == day }.associateBy { it.id }
    return dailyMixes(ranked, day).map { mix ->
        today["mix:${mix.art}"]?.takeUnless { it.songs.any(Song::retired) }?.let { mix.copy(songs = it.songs) } ?: mix
    }
}
