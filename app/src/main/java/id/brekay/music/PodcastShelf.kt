package id.brekay.music

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.util.Locale

@Composable
internal fun PodcastShelf(source: MusicSource, actions: SongActions) {
    val tv = LocalTv.current
    val margin = if (tv) 0.dp else inset
    val context = LocalContext.current.applicationContext
    val store = remember(source) {
        (source as? PodcastSource)?.let { PodcastStore(context.getSharedPreferences("podcasts", 0), it) }
    }
    var genre by rememberSaveable { mutableStateOf(PodcastGenre.POPULAR) }

    var refresh by remember(genre) { mutableIntStateOf(0) }
    var feed by remember(genre) { mutableStateOf<PodcastFeed?>(null) }
    var busy by remember(genre) { mutableStateOf(true) }
    var failed by remember(genre) { mutableStateOf(false) }
    val saver = actions.library.dataSaver
    val manual = refresh > 0
    LaunchedEffect(store, genre, refresh, saver) {
        busy = true
        failed = false
        val selected = genre
        val now = System.currentTimeMillis()
        try {
            if (store == null) {
                failed = true
                return@LaunchedEffect
            }
            val cached = withContext(Dispatchers.IO) { store.cached(selected, now) }
            feed = cached
            if (!manual && (saver || cached?.stale == false)) return@LaunchedEffect
            delay(180)
            val fresh = withContext(Dispatchers.IO) { store.refresh(selected, now) }
            failed = fresh == null
            feed = fresh ?: cached
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (_: Exception) {
            failed = true
        } finally {
            busy = false
        }
    }

    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().padding(start = margin, end = margin / 2)
            .heightIn(min = if (tv) 54.dp else 68.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f).padding(vertical = 10.dp)) {
                Label("Podcast", if (tv) 24 else 29, Heavy)
                Label("Tonton video atau dengarkan audionya", 13, color = Grey)
            }
            if (busy) CircularProgressIndicator(Modifier.size(18.dp), color = Accent, strokeWidth = 2.dp)
            Action(R.drawable.ic_refresh, "Segarkan podcast", 22, Accent) { if (!busy) refresh++ }
        }
        LazyRow(contentPadding = PaddingValues(horizontal = margin),
            horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            PodcastGenre.entries.forEach { choice ->
                item(key = choice.name) { Pill(choice.title, genre == choice) { genre = choice } }
            }
        }
        val episodes = feed?.episodes.orEmpty()
        val queue = remember(episodes) { episodes.map { it.song } }
        if (episodes.isNotEmpty()) {
            val hint = when {
                failed -> "Pembaruan gagal  ·  Daftar tersimpan"
                feed?.stale == true -> "Daftar tersimpan"
                else -> "${genre.title}  ·  ${episodes.size} episode di YouTube Indonesia"
            }
            Label(hint, 12, Bold, Grey, Modifier.padding(horizontal = margin, vertical = 12.dp), lines = 2)
            key(genre) {
                LazyVerticalGrid(columns = GridCells.Fixed(if (tv) 3 else 1),
                    modifier = Modifier.weight(1f).fillMaxWidth(),
                    contentPadding = PaddingValues(start = margin, end = margin, bottom = 32.dp),
                    horizontalArrangement = Arrangement.spacedBy(16.dp),
                    verticalArrangement = Arrangement.spacedBy(18.dp)) {
                    itemsIndexed(episodes, key = { _, entry -> entry.song.videoId }) { index, entry ->
                        EpisodeCard(entry, index, { actions.playback.watch(queue, index) },
                            { actions.playback.play(queue, index) }, { actions.options(entry.song) })
                    }
                }
            }
        } else if (!busy) {
            if (saver && !manual && !failed) {
                EmptyState(R.drawable.ic_podcast, "Hemat data aktif",
                    "Muat episode pilihanmu menggunakan koneksi internet.") {
                    PrimaryButton("Muat podcast", R.drawable.ic_refresh) { refresh++ }
                }
            } else {
                EmptyState(R.drawable.ic_podcast, "Podcast belum tersedia",
                    "Coba genre lain atau periksa koneksi internet.") {
                    PrimaryButton("Coba lagi", R.drawable.ic_refresh) { refresh++ }
                }
            }
        }
    }
}

private fun PodcastEpisode.stats(): String {
    val count = when {
        views >= 1_000_000 -> String.format(Locale.forLanguageTag("id-ID"), "%.1f jt", views / 1e6)
        views >= 1_000 -> "${views / 1000} rb"
        views >= 0 -> views.toString()
        else -> null
    }
    val days = (System.currentTimeMillis() - published) / 86_400_000
    val date = when {
        published <= 0 -> null
        days <= 0 -> "Hari ini"
        days == 1L -> "Kemarin"
        else -> "$days hari lalu"
    }
    return listOfNotNull(count?.let { "$it tayangan" }, date).joinToString("  ·  ")
}

@Composable
internal fun EpisodeCard(entry: PodcastEpisode, index: Int, video: () -> Unit, audio: () -> Unit, options: (() -> Unit)?) {
    val song = entry.song
    val length = remember(song.seconds) {
        val seconds = song.seconds
        if (seconds < 3600) clock(seconds * 1000L)
        else String.format(Locale.ROOT, "%d:%02d:%02d", seconds / 3600, seconds / 60 % 60, seconds % 60)
    }
    val info = remember(entry) { entry.stats() }
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(Surface.copy(.72f))) {
        Column(Modifier.fillMaxWidth().tvFocus().clickable(onClick = video)) {
            Box(Modifier.fillMaxWidth().aspectRatio(16f / 9f).clip(RoundedCornerShape(16.dp))) {
                SongCover(song, Modifier.matchParentSize())
                Box(Modifier.matchParentSize().background(Brush.verticalGradient(
                    0f to Color.Black.copy(.33f), .4f to Color.Transparent, 1f to Color.Black.copy(.58f))))
                Box(Modifier.padding(12.dp).clip(CircleShape).background(Neon)
                    .padding(horizontal = 10.dp, vertical = 4.dp)) {
                    Label("#${index + 1}", 13, Heavy, Black)
                }
                Box(Modifier.align(Alignment.Center).size(44.dp).clip(CircleShape)
                    .background(Black.copy(.60f)), Alignment.Center) {
                    Glyph(R.drawable.ic_play_arrow, "Tonton ${song.title}", 30)
                }
                Label(length, 12, Bold, White, Modifier.align(Alignment.BottomEnd).padding(12.dp)
                    .clip(RoundedCornerShape(6.dp)).background(Color.Black.copy(.8f))
                    .padding(horizontal = 7.dp, vertical = 4.dp))
            }
            Column(Modifier.padding(start = 14.dp, top = 12.dp, end = 14.dp, bottom = 5.dp)) {
                Label(song.artist, 13, Bold, Accent)
                Label(song.title, 16, Heavy, White, Modifier.padding(top = 4.dp), lines = 2)
                if (info.isNotBlank()) Label(info, 12, color = Grey, modifier = Modifier.padding(top = 6.dp))
            }
        }
        Row(Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically) {
            Row(Modifier.height(40.dp).clip(CircleShape).background(Neon).tvFocus(true)
                .clickable(onClick = video).padding(horizontal = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                Glyph(R.drawable.ic_video, size = 18, tint = Black)
                Spacer(Modifier.width(5.dp))
                Label("Tonton", 13, Heavy, Black)
            }
            Spacer(Modifier.width(6.dp))
            Row(Modifier.height(40.dp).clip(CircleShape).background(White.copy(.07f)).tvFocus(true)
                .clickable(onClick = audio).padding(horizontal = 10.dp),
                verticalAlignment = Alignment.CenterVertically) {
                Glyph(R.drawable.ic_podcast, size = 19, tint = Accent)
                Spacer(Modifier.width(6.dp))
                Label("Dengarkan", 13, Bold)
            }
            Spacer(Modifier.weight(1f))
            if (options != null) Action(R.drawable.ic_more_horiz, "Opsi ${song.title}", 23, Grey, options)
        }
    }
}
