package id.brekay.music

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp


internal const val PERSONAL = "personal"

internal fun Song.identity() = normalizedCredit

internal fun List<Song>.prefer(predicate: (Song) -> Boolean): List<Song> {
    val (first, rest) = partition(predicate)
    return first + rest
}

internal fun rankSongs(library: Library): List<Song> {
    val favorites = library.favorites
    val recent = library.recent
    val liked = favorites.map { it.identity() }.toSet()
    val played = recent.withIndex().groupBy { it.value.identity() }
    val known = (favorites + recent).distinctBy { it.identity() }
    val artists = known.groupingBy { it.artist }.eachCount()
    val scores = known.associateWith { song ->
        val id = song.identity()
        val entries = played[id].orEmpty()
        val count = entries.sumOf { library.plays[it.value.key] ?: 1 }
        val bonus = entries.firstOrNull()?.let { 2.0 / (1 + it.index) } ?: 0.0
        val affinity = if (song.artist == library.topArtist) 1.0 else 0.0
        val favorite = if (id in liked) 6.0 else 0.0
        4 * kotlin.math.log2(count + 1.0) + favorite + bonus + affinity +
            artists.getValue(song.artist).coerceAtMost(4) * .25
    }
    return known.sortedByDescending(scores::getValue)
}

internal fun personalMix(ranked: List<Song>, related: List<Song>, rotation: Long): Mix {
    val starter = mixes.flatMap { it.songs }.shuffled(kotlin.random.Random(rotation))
    if (ranked.isEmpty()) {
        return Mix("Mix untukmu", PERSONAL, (related.take(8) + starter).asSequence().distinctBy { it.identity() }.distinctBy { it.key }.take(50).toList())
    }
    val artists = ranked.take(8).filterNot { it.isLocal }.map { it.artist.lowercase() }.toSet()
    val nearby = mixes.filter { mix -> mix.songs.any { it.artist.lowercase() in artists } }
        .flatMap { it.songs }
    val known = ranked.map { it.identity() }.toSet()
    val discoveries = (related + nearby).distinctBy { it.identity() }
        .filterNot { it.identity() in known }.shuffled(kotlin.random.Random(rotation))
        .prefer { it.artist.lowercase() in artists }
    // Keep familiar tracks prominent and interleave new ones, with a stable order until refreshed.
    val selection = buildList {
        var next = 0
        for ((i, song) in ranked.take(20).withIndex()) {
            add(song)
            if (i % 2 == 1 && next < discoveries.size) add(discoveries[next++])
        }
        addAll(discoveries.drop(next))
        addAll(starter)
    }.asSequence().distinctBy { it.identity() }.distinctBy { it.key }.take(50).toList()
    return Mix("Mix untukmu", PERSONAL, selection)
}

@Composable
internal fun PersonalCard(mix: Mix, starter: Boolean, actions: SongActions, open: (Mix) -> Unit) {
    val shape = RoundedCornerShape(18.dp)
    Row(Modifier.padding(horizontal = inset).fillMaxWidth().clip(shape)
        .background(Brush.horizontalGradient(listOf(Color(0xFF292137), Color(0xFF191620))))
        .border(1.dp, White.copy(.085f), shape).clickable { open(mix) }
        .padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.width(85.dp).height(64.dp)) {
            Box(Modifier.align(Alignment.CenterEnd).size(60.dp).clip(CircleShape)
                .background(Brush.sweepGradient(listOf(Black, Color(0xFF514562), Black,
                    Color(0xFF625475), Black))).border(1.dp, White.copy(.17f), CircleShape),
                contentAlignment = Alignment.Center) {
                Box(Modifier.size(20.dp).background(Neon, CircleShape))
            }
            Mosaic(mix, Modifier.size(64.dp).clip(RoundedCornerShape(9.dp)))
        }
        Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
            Label(mix.name, 18, Heavy, spacing = -.6)
            Spacer(Modifier.height(4.dp))
            Label(if (starter) "Sukai lagu untuk menyesuaikan mix ini." else mix.artists,
                12, color = Grey, lines = 2)
        }
        Box(Modifier.size(46.dp).clip(CircleShape).background(White.copy(.11f))
            .clickable { actions.playback.play(mix.songs) }, Alignment.Center) {
            Glyph(R.drawable.ic_play_arrow, "Putar mix untukmu", 29, White)
        }
    }
    Spacer(Modifier.height(12.dp))
}

@Composable
internal fun Mosaic(mix: Mix, modifier: Modifier) {
    val art = mix.songs.map { it.artwork }.filter { it.isNotBlank() }.distinct().take(4)
    Box(modifier.background(MixGradient),
        Alignment.Center) {
        if (art.size >= 4) {
            Column(Modifier.matchParentSize()) {
                for (row in 0..1) {
                    Row(Modifier.weight(1f)) {
                        for (col in 0..1) Cover(art[row*2 + col], Modifier.weight(1f).fillMaxHeight())
                    }
                }
            }
        } else if (art.isNotEmpty()) {
            Cover(art.first(), Modifier.matchParentSize())
        }
        Box(Modifier.fillMaxSize(.42f).clip(CircleShape).background(Black.copy(.86f))
            .padding(5.dp), Alignment.Center) {
            androidx.compose.material3.Icon(androidx.compose.ui.res.painterResource(R.drawable.mark),
                null, Modifier.fillMaxSize(.84f), tint = Accent)
        }
    }
}
