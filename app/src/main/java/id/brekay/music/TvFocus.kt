package id.brekay.music

import android.view.KeyEvent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.dp
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.window.Dialog

internal val LocalTv = staticCompositionLocalOf { false }

// Only retain live requesters. A page can be recreated after opening the player or a playlist.
internal class TvFocusMemory {
    var last: Int? = null
    val targets = mutableMapOf<Int, FocusRequester>()
    fun restore() = targets[last]?.requestFocus() == true
}

internal val LocalTvFocusMemory = staticCompositionLocalOf<TvFocusMemory?> { null }

@Composable
internal fun Modifier.tvVerticalExit(): Modifier {
    if (!LocalTv.current) return this
    val manager = LocalFocusManager.current
    return onPreviewKeyEvent { event ->
        val direction = when (event.key) {
            Key.DirectionUp -> FocusDirection.Up
            Key.DirectionDown -> FocusDirection.Down
            else -> return@onPreviewKeyEvent false
        }
        if (event.type == KeyEventType.KeyDown) manager.moveFocus(direction)
        true
    }
}

// Keep focus inside the item's bounds so the first and last cards never lose their outline.
@Composable
internal fun Modifier.tvFocus(round: Boolean = false): Modifier {
    if (!LocalTv.current) return this
    val focus = remember { mutableStateOf(false) }
    val memory = LocalTvFocusMemory.current
    val slot = currentCompositeKeyHash
    val target = if (memory == null) this else {
        val requester = remember { FocusRequester() }
        DisposableEffect(memory, slot, requester) {
            memory.targets[slot] = requester
            onDispose { memory.targets.remove(slot, requester) }
        }
        focusRequester(requester)
    }
    return target.focusProperties { canFocus = true }.onFocusChanged {
        focus.value = it.isFocused
        if (it.isFocused) memory?.last = slot
    }.drawWithContent {
        drawContent()
        if (focus.value) {
            val border = 2.6.dp.toPx()
            val radius = CornerRadius(if (round) size.minDimension / 2 else 10.dp.toPx())
            drawRoundRect(White.copy(.12f), cornerRadius = radius)
            drawRoundRect(White, Offset(border / 2, border / 2),
                size.copy(width = (size.width - border).coerceAtLeast(0f),
                    height = (size.height - border).coerceAtLeast(0f)),
                radius, style = Stroke(border))
        }
    }
}

@Composable
internal fun TvDialog(close: () -> Unit, content: @Composable () -> Unit) {
    Dialog(onDismissRequest = close) {
        val focus = remember { FocusRequester() }
        val input = LocalInputModeManager.current
        Column(Modifier.widthIn(max = 490.dp).fillMaxWidth().padding(vertical = 16.dp)
            .clip(RoundedCornerShape(18.dp)).background(Surface)
            .verticalScroll(rememberScrollState()).focusRequester(focus).padding(14.dp),
            horizontalAlignment = Alignment.CenterHorizontally) {
            CompositionLocalProvider(LocalTvFocusMemory provides null) { content() }
        }
        LaunchedEffect(Unit) {
            input.requestInputMode(InputMode.Keyboard)
            withFrameNanos { }
            focus.requestFocus()
        }
    }
}

internal fun Playback.handleMediaKey(event: KeyEvent): Boolean {
    if (song == null) return false
    val down = event.action == KeyEvent.ACTION_DOWN
    val first = down && event.repeatCount == 0
    when (event.keyCode) {
        KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE, KeyEvent.KEYCODE_HEADSETHOOK -> if (first) toggle()
        KeyEvent.KEYCODE_MEDIA_PLAY -> if (first && !playing) toggle()
        KeyEvent.KEYCODE_MEDIA_PAUSE -> if (first && playing) toggle()
        KeyEvent.KEYCODE_MEDIA_NEXT -> if (first) skip(true)
        KeyEvent.KEYCODE_MEDIA_PREVIOUS -> if (first) skip(false, restart = false)
        KeyEvent.KEYCODE_MEDIA_FAST_FORWARD -> if (down) seek(position + 10_000)
        KeyEvent.KEYCODE_MEDIA_REWIND -> if (down) seek(position - 10_000)
        else -> return false
    }
    return true
}
