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
import androidx.compose.runtime.saveable.rememberSaveable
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
internal fun PlayerCover(song: Song, playback: Playback, library: Library, edge: Dp, art: PlayingArtwork) {
    val palette = LocalPlayerColors.current
    var flipped by rememberSaveable(song.key) { mutableStateOf(false) }
    var vinyl by rememberSaveable { mutableStateOf(false) }
    val flip = key(song.key) {
        animateFloatAsState(if (flipped) 180f else 0f, tween(520), label = "Balik sampul")
    }
    val front by remember(flip) { derivedStateOf { flip.value <= 90f } }
    val reveal = remember(song.key) { Animatable(0f) }
    LaunchedEffect(song.key) { reveal.animateTo(1f, tween(350)) }
    val spin = remember(song.key) { mutableFloatStateOf(0f) }
    LaunchedEffect(song.key, vinyl, flipped, playback.playing, playback.loading) {
        if (vinyl && !flipped && playback.playing && !playback.loading) {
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
        Box(Modifier.matchParentSize().graphicsLayer {
            rotationY = flip.value
            cameraDistance = 14 * density
            val scale = .93f + .07f * reveal.value
            scaleX = scale
            scaleY = scale
            alpha = reveal.value
        }.semantics { contentDescription = if (flipped) "Kembali ke sampul" else "Balik sampul untuk info lagu" }
            .tvFocus().clickable { flipped = !flipped }) {
            if (front) {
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
            } else {
                key(song.key) {
                    FactFace(song, playback, library, edge, Modifier.matchParentSize().graphicsLayer { rotationY = 180f })
                }
            }
        }
        if (!flipped) {
            Row(Modifier.align(Alignment.BottomEnd).padding(10.dp).clip(CircleShape).background(Black.copy(.78f))) {
                ModeAction(R.drawable.ic_disc, if (vinyl) "Sampul persegi" else "Putar sampul",
                    22, vinyl) { vinyl = !vinyl }
                Action(R.drawable.ic_info, "Info lagu", 21) { flipped = true }
            }
        }
    }
}
