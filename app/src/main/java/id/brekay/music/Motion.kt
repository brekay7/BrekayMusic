package id.brekay.music

import androidx.compose.animation.core.*
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlin.math.abs

internal fun Modifier.swipeAcross(enabled: Boolean = true, slide: (Boolean) -> Unit): Modifier = composed {
    val current by rememberUpdatedState(slide)
    if (!enabled) this else pointerInput(Unit) {
        var distance = 0f
        detectHorizontalDragGestures(
            onDragStart = { distance = 0f },
            onDragEnd = { if (abs(distance) >= 54.dp.toPx()) current(distance < 0) },
            onHorizontalDrag = { change, dx -> change.consume(); distance += dx }
        )
    }
}

@Composable
internal fun PlayerCover(song: Song, playback: Playback, edge: Dp, art: PlayingArtwork,
    video: CoverVideo?, videoBounds: Modifier, vinylMode: MutableState<Boolean>) {
    val palette = LocalPlayerColors.current
    var vinyl by vinylMode
    val reveal = remember(song.key, video != null) { Animatable(0f) }
    LaunchedEffect(reveal) { reveal.animateTo(1f, tween(300)) }
    if (video != null) {
        InlineVideo(video, videoBounds.then(if (video.full) Modifier else Modifier.graphicsLayer {
            rotationY = -82f * (1f - reveal.value)
            cameraDistance = 14 * density
            alpha = reveal.value
        }.clip(RoundedCornerShape(18.dp))))
        return
    }
    val spin = remember(song.key) { mutableFloatStateOf(0f) }
    LaunchedEffect(song.key, vinyl, playback.playing, playback.loading) {
        if (vinyl && playback.playing && !playback.loading) {
            var last = withInfiniteAnimationFrameMillis { it }
            while (true) {
                withInfiniteAnimationFrameMillis { now ->
                    spin.floatValue = (spin.floatValue + (now - last).coerceAtMost(80L) * .018f) % 360f
                    last = now
                }
            }
        }
    }
    Box(Modifier.size(edge).swipeAcross { playback.skip(it, restart = false) }) {
        val openVideo = if (song.isLocal) Modifier else Modifier
            .semantics { contentDescription = "Balik sampul untuk video" }
            .tvFocus().clickable(onClick = playback::showVideo)
        Box(Modifier.matchParentSize().graphicsLayer {
            val scale = .93f + .07f * reveal.value
            scaleX = scale
            scaleY = scale
            alpha = reveal.value
        }.then(openVideo)) {
            if (vinyl) {
                Box(Modifier.matchParentSize().clip(CircleShape).background(Brush.sweepGradient(listOf(
                    Black, Color(0xFF333333), Black, Color(0xFF202020), Black)))
                    .border(1.dp, White.copy(.22f), CircleShape), Alignment.Center) {
                    repeat(7) { groove ->
                        Box(Modifier.fillMaxSize(.97f - groove * .022f).border(1.dp, White.copy(.07f), CircleShape))
                    }
                    PlayingCover(song, art, Modifier.fillMaxSize(.8f).graphicsLayer { rotationZ = spin.floatValue }
                        .clip(CircleShape), true)
                    Box(Modifier.fillMaxSize(.16f).clip(CircleShape).background(Black)
                        .border(2.dp, palette.controls, CircleShape), Alignment.Center) {
                        Box(Modifier.size(10.dp).clip(CircleShape).background(palette.accent))
                    }
                }
            } else {
                PlayingCover(song, art, Modifier.matchParentSize().clip(RoundedCornerShape(23.dp)), true)
            }
        }
        Row(Modifier.align(Alignment.BottomEnd).padding(10.dp).clip(CircleShape).background(Black.copy(.78f))) {
            ModeAction(R.drawable.ic_disc, if (vinyl) "Sampul persegi" else "Putar sampul",
                22, vinyl) { vinyl = !vinyl }
            if (!song.isLocal) Action(R.drawable.ic_video, "Putar video di sampul", 22, click = playback::showVideo)
        }
    }
}
