@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)

package id.brekay.music

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay

@Composable
internal fun QueueSheet(playback: Playback, library: Library, close: () -> Unit) {
    var save by remember { mutableStateOf(false) }
    ModalBottomSheet(onDismissRequest = close, containerColor = Surface,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        if (save) {
            SaveQueueForm(playback.queue, library) { save = false }
            return@ModalBottomSheet
        }
        Row(Modifier.padding(horizontal = inset), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Label("Antrean", 23, Heavy)
                Label(playback.radioTitle?.let { "Radio · $it" } ?: "Seret ikon garis untuk mengurutkan", 12, color = Grey)
            }
            TextButton(onClick = { save = true }, enabled = playback.queue.isNotEmpty()) {
                Glyph(R.drawable.ic_bookmark, size = 19, tint = Accent)
                Label("Simpan", 14, Bold, Accent)
            }
        }
        Spacer(Modifier.height(10.dp))
        QueueList(playback, close, Modifier.fillMaxHeight(.68f))
    }
}

@Composable
private fun QueueRow(song: Song, selected: Boolean, play: () -> Unit) {
    SongRow(song, selected, play) {
        if (selected) Glyph(R.drawable.ic_equalizer, "Dipilih", 20, Accent)
        Box(Modifier.size(48.dp), Alignment.Center) {
            Glyph(R.drawable.ic_drag, "Geser ${song.title}", 23, Grey)
        }
    }
}

@Composable
internal fun QueueList(playback: Playback, close: () -> Unit, modifier: Modifier = Modifier) {
    val queue = playback.queue
    val list = rememberLazyListState(playback.index.coerceAtLeast(0))
    val density = LocalDensity.current
    val row = with(density) { 68.dp.roundToPx() }
    var from by remember(queue) { mutableIntStateOf(-1) }
    var y by remember(queue) { mutableFloatStateOf(0f) }
    val target by remember(queue, row) { derivedStateOf {
        if (from < 0) -1 else (list.firstVisibleItemIndex +
            ((y + list.firstVisibleItemScrollOffset + row / 2) / row).toInt()).coerceIn(queue.indices)
    } }
    LaunchedEffect(from, queue) {
        while (from >= 0) {
            val bottom = list.layoutInfo.viewportEndOffset
            val speed = when {
                y < row * .35f -> -.12f
                y + row * 1.35f > bottom -> .12f
                else -> 0f
            }
            if (speed != 0f) list.scrollBy(row * speed)
            delay(16)
        }
    }
    // Handle gestures on the viewport so autoscroll can recycle rows without losing the drag.
    Box(modifier.fillMaxWidth().clipToBounds().pointerInput(queue, row) {
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false)
            if (down.position.x < size.width - 60.dp.toPx()) return@awaitEachGesture
            val item = list.layoutInfo.visibleItemsInfo.firstOrNull {
                down.position.y >= it.offset && down.position.y < it.offset + it.size
            } ?: return@awaitEachGesture
            down.consume()
            from = item.index
            y = item.offset.toFloat()
            try {
                val finished = drag(down.id) { move ->
                    y = (y + move.positionChange().y).coerceIn(-row * .4f, size.height - row * .6f)
                    move.consume()
                }
                if (finished) playback.move(from, target)
            } finally {
                from = -1
            }
        }
    }) {
        LazyColumn(state = list, modifier = Modifier.fillMaxSize()) {
            itemsIndexed(queue) { index, song ->
                val delta by animateFloatAsState(when {
                    from < 0 -> 0f
                    index in (from + 1)..target -> -row.toFloat()
                    index in target until from -> row.toFloat()
                    else -> 0f
                }, label = "Urutan lagu")
                Box(Modifier.height(68.dp).graphicsLayer {
                    translationY = delta
                    alpha = if (from == index) 0f else 1f
                }.semantics {
                    customActions = buildList {
                        if (index > 0) add(CustomAccessibilityAction("Pindah ke atas") { playback.move(index, index - 1); true })
                        if (index < queue.lastIndex) add(CustomAccessibilityAction("Pindah ke bawah") { playback.move(index, index + 1); true })
                    }
                }) {
                    QueueRow(song, index == playback.index) { playback.go(index); close() }
                }
            }
        }
        queue.getOrNull(from)?.let { song ->
            Box(Modifier.fillMaxWidth().height(68.dp).graphicsLayer { translationY = y; shadowElevation = 12.dp.toPx() }
                .background(androidx.compose.ui.graphics.Color(0xFF492853))) {
                QueueRow(song, true) {}
            }
        }
    }
}
