package id.brekay.music

import androidx.activity.compose.BackHandler
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.focusGroup
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.foundation.interaction.collectIsDraggedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay

@Composable
internal fun LyricsScreen(song: Song, playback: Playback, library: Library,
    lookup: suspend (Song, Long) -> Lyrics?, close: () -> Unit) {
    BackHandler(onBack = close)
    val tv = LocalTv.current
    val palette = LocalPlayerColors.current
    val exit = remember { FocusRequester() }
    val seconds = playback.duration / 1000
    var attempt by remember { mutableIntStateOf(0) }
    var lyrics by remember { mutableStateOf<Lyrics?>(null) }
    var loading by remember { mutableStateOf(true) }
    var failed by remember { mutableStateOf(false) }
    LaunchedEffect(song, seconds, attempt) {
        loading = true
        failed = false
        try {
            lyrics = lookup(song, seconds)
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (_: Exception) {
            failed = true
        } finally {
            loading = false
        }
    }
    Column(Modifier.fillMaxSize().padding(top = 10.dp, bottom = 14.dp),
        horizontalAlignment = Alignment.CenterHorizontally) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 10.dp).heightIn(min = 56.dp),
            verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.focusRequester(exit)) { Action(R.drawable.ic_expand_more, "Tutup lirik", 32, White, close) }
            Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                Label(song.title, 17, Heavy, White)
                Label(song.artist.artistName(), 14, color = White.copy(.86f))
            }
            val liked = library.liked(song)
            Action(if (liked) R.drawable.ic_favorite else R.drawable.ic_favorite_border,
                if (liked) "Hapus dari favorit" else "Sukai lagu", 24, if (liked) palette.accent else White.copy(.84f)) { library.toggle(song) }
        }
        Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
            val sheet = lyrics
            when {
                sheet != null && sheet.lines.isNotEmpty() -> LyricLines(sheet, playback, exit)
                loading -> CircularProgressIndicator(color = White)
                else -> Column(Modifier.padding(inset), horizontalAlignment = Alignment.CenterHorizontally) {
                    Label(when {
                        failed -> "Lirik gagal dimuat."
                        sheet?.instrumental == true -> "Lagu instrumental"
                        else -> "Lirik belum tersedia untuk lagu ini."
                    }, 24, Heavy, White, lines = 3, center = true)
                    if (sheet?.instrumental != true) {
                        Spacer(Modifier.height(20.dp))
                        PrimaryButton("Coba lagi", R.drawable.ic_refresh) { attempt++ }
                    }
                }
            }
        }
        Column(Modifier.widthIn(max = 510.dp).fillMaxWidth().padding(horizontal = 22.dp)) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 5.dp),
                horizontalArrangement = Arrangement.SpaceBetween) {
                Label(when {
                    loading -> "Mencari lirik…"
                    lyrics?.timed == true -> if (tv) "OK untuk melompat ke baris" else "Ketuk baris untuk melompat"
                    lyrics?.lines?.isNotEmpty() == true -> "Lirik tanpa sinkronisasi"
                    else -> "Lirik"
                }, 12, Bold, White.copy(.86f), modifier = Modifier.weight(1f))
                Label(lyrics?.source.orEmpty(), 11, Heavy, White.copy(.86f), spacing = 1.1)
            }
            if (!tv) SeekBar(playback, palette.accent, White)
            if (!tv) Row(Modifier.fillMaxWidth().padding(top = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(32.dp, Alignment.CenterHorizontally),
                verticalAlignment = Alignment.CenterVertically) {
                Action(R.drawable.ic_skip_previous, "Lagu sebelumnya", 36) { playback.skip(false) }
                PlayToggle(playback, true)
                Action(R.drawable.ic_skip_next, "Lagu berikutnya", 36) { playback.skip(true) }
            }
        }
    }
}

@Composable
private fun LyricLines(lyrics: Lyrics, playback: Playback, exit: FocusRequester) {
    val tv = LocalTv.current
    var browsing by remember { mutableStateOf(false) }
    val list = rememberLazyListState()
    val active by remember(lyrics, playback) { derivedStateOf { lyrics.activeLine(playback.position) } }
    val dragging by list.interactionSource.collectIsDraggedAsState()
    var follow by remember { mutableStateOf(true) }
    LaunchedEffect(dragging, follow, list.isScrollInProgress) {
        if (dragging) follow = false
        else if (!follow && !list.isScrollInProgress) {
            delay(6000)
            follow = true
        }
    }
    BoxWithConstraints(Modifier.fillMaxSize().padding(vertical = 10.dp)) {
        val anchor = with(LocalDensity.current) { (maxHeight * .30f).roundToPx() }
        LaunchedEffect(active, follow, anchor, browsing) {
            if (follow && lyrics.timed && !browsing) list.animateScrollToItem(active.coerceAtLeast(0), -anchor)
        }
        val fade = Modifier.graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
            .drawWithCache {
                val mask = Brush.verticalGradient(0f to Color.Transparent, .06f to White,
                    .91f to White, 1f to Color.Transparent)
                onDrawWithContent {
                    drawContent()
                    drawRect(mask, blendMode = BlendMode.DstIn)
                }
            }
        val control = if (tv) Modifier.onFocusChanged { browsing = it.hasFocus }.focusGroup() else fade
        LazyColumn(Modifier.fillMaxSize().then(control), state = list,
            contentPadding = PaddingValues(start = 25.dp, end = 25.dp, top = 24.dp,
                bottom = if (lyrics.timed) maxHeight * .65f else 44.dp)) {
            itemsIndexed(lyrics.lines) { index, line ->
                val current = active == index
                val emphasis by animateFloatAsState(if (current || !lyrics.timed) 1f else 0f,
                    animationSpec = tween(340), label = "Gerak lirik")
                val ink by animateColorAsState(when {
                    current -> LocalPlayerColors.current.lyric
                    !lyrics.timed -> White
                    index < active -> White.copy(.50f)
                    else -> White.copy(.61f)
                }, animationSpec = tween(280), label = "Sorotan lirik")
                val tap = if (line.timeMs != null) Modifier.tvFocus().clickable {
                    playback.seek(line.timeMs)
                    if (tv) exit.requestFocus()
                    follow = true
                } else if (tv) Modifier.tvFocus().focusable() else Modifier
                Label(line.text, if (maxWidth < 360.dp) 23 else 27, Heavy, ink,
                    Modifier.fillMaxWidth().semantics { selected = current }.then(tap)
                        .graphicsLayer {
                            transformOrigin = TransformOrigin(0f, .5f)
                            scaleX = .92f + .08f * emphasis
                            scaleY = scaleX
                            translationY = (1f - emphasis) * 3.dp.toPx()
                        }.padding(vertical = 10.dp), lines = Int.MAX_VALUE)
            }
        }
        if (!follow && lyrics.timed) {
            Box(Modifier.align(Alignment.BottomCenter).clip(CircleShape).background(White)
                .clickable { follow = true }.padding(horizontal = 19.dp, vertical = 11.dp)) {
                Label("Ikuti lirik", 14, Bold, Black)
            }
        }
    }
}
