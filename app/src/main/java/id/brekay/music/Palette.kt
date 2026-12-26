package id.brekay.music

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import kotlin.math.abs
import kotlin.math.min

// Blend in sRGB so the darkest areas stay close to black.
private fun Color.toward(end: Color, fraction: Float) = Color(
    red + (end.red - red) * fraction,
    green + (end.green - green) * fraction,
    blue + (end.blue - blue) * fraction
)

private val Night = Color(0xFF07060A)
internal val Violet = Color(0xFFAD87FF)
internal val Pink = Color(0xFFFF7BBD)
internal val MixGradient = Brush.linearGradient(listOf(
    Color(0xFF392065), Color(0xFF211731), Color(0xFF531B3E)
))

internal fun Modifier.brekayBackground() = drawWithCache {
    val depth = min(size.height * .78f, 560f * density)
    val purple = Brush.verticalGradient(
        0f to Color(0xFF201534), .42f to Color(0xFF130E1F), 1f to Black, endY = depth)
    val pink = Brush.radialGradient(
        listOf(Color(0xFF9A335D).copy(.44f), Color(0xFFAC3080).copy(0f)),
        center = Offset(size.width * .99f, -depth * .02f), radius = depth * .68f)
    onDrawBehind {
        drawRect(purple)
        drawRect(pink)
    }
}

@Immutable
internal data class CoverColors(val primary: Color, val secondary: Color) {
    // Limit the light behind white text, even for yellow, cyan and all-white covers.
    private fun Color.shade(): Color {
        val amount = .62f - .26f * luminance()
        return Night.toward(this, amount)
    }

    val top = primary.shade()
    val side = secondary.shade()
    val base = Night.toward(primary, .036f)
    val accent = primary.toward(Color.White, .60f)
    val lyric = primary.toward(Color.White, .80f)
    val secondaryAccent = secondary.toward(Color.White, .48f)
    val controls = Brush.linearGradient(listOf(primary.toward(Color.White, .45f), secondaryAccent))
    val panel = Brush.linearGradient(listOf(top, base, side.toward(base, .38f)))
    val mini = Brush.horizontalGradient(listOf(top.toward(base, .24f), side.toward(base, .50f)))
}

// The placeholder and its backdrop share the same ink before the album image arrives.
internal val BrekayColors = CoverColors(Color(0xFFA256FF), Color(0xFFFF478E))
internal val LocalPlayerColors = compositionLocalOf { BrekayColors }

@Composable
internal fun animatedCoverColors(target: CoverColors): CoverColors {
    val primary by animateColorAsState(target.primary, tween(440), label = "Warna sampul")
    val secondary by animateColorAsState(target.secondary, tween(440), label = "Aksen sampul")
    return remember(primary, secondary) { CoverColors(primary, secondary) }
}

internal fun Modifier.coverBackground(colors: CoverColors) = drawWithCache {
    val wash = Brush.verticalGradient(
        0f to colors.top, .56f to colors.top.toward(colors.base, .79f), .90f to colors.base)
    val glow = Brush.radialGradient(
        listOf(colors.side, colors.side.copy(0f)),
        center = Offset(size.width * 1.02f, size.height * .18f),
        radius = min(size.width * 1.04f, size.height * .67f))
    onDrawBehind {
        drawRect(wash)
        drawRect(glow)
    }
}

// Extract the same center crop that ContentScale.Crop shows in the square player.
// Only the tiny sample is read back. Coil owns the source bitmap.
internal fun extractCoverColors(bitmap: Bitmap): CoverColors {
    val side = min(bitmap.width, bitmap.height)
    val x = (bitmap.width - side) / 2
    val y = (bitmap.height - side) / 2
    val n = 40
    val sample = Bitmap.createBitmap(n, n, Bitmap.Config.ARGB_8888)
    val pixels = IntArray(n * n)
    try {
        Canvas(sample).drawBitmap(bitmap, Rect(x, y, x + side, y + side),
            Rect(0, 0, n, n), Paint(Paint.FILTER_BITMAP_FLAG))
        sample.getPixels(pixels, 0, n, 0, 0, n, n)
    } finally {
        sample.recycle()
    }
    return colorsFromPixels(pixels)
}

internal fun colorsFromPixels(pixels: IntArray): CoverColors {
    // Group adjacent shades by hue. A small saturated detail can tint an otherwise
    // neutral photograph, without letting one bright pixel dominate the whole frame.
    val bins = 24
    val weights = FloatArray(bins)
    val reds = FloatArray(bins)
    val greens = FloatArray(bins)
    val blues = FloatArray(bins)
    var opaque = 0
    var brightness = 0f
    for (pixel in pixels) {
        if ((pixel ushr 24) < 128) continue
        val r = (pixel ushr 16 and 255) / 255f
        val g = (pixel ushr 8 and 255) / 255f
        val b = (pixel and 255) / 255f
        val high = maxOf(r, g, b)
        val spread = high - minOf(r, g, b)
        opaque++
        brightness += high
        if (spread < .055f || high < .095f) continue
        val hue = when (high) {
            r -> (g - b) / spread
            g -> (b - r) / spread + 2f
            else -> (r - g) / spread + 4f
        }
        val bin = ((hue + 6f) * (bins / 6f) + .5f).toInt() % bins
        val weight = .08f + spread * (.4f + high)
        weights[bin] += weight
        reds[bin] += weight * r
        greens[bin] += weight * g
        blues[bin] += weight * b
    }
    if (opaque == 0) return BrekayColors
    val first = weights.indices.maxBy { weights[it] }
    if (weights[first] < opaque * .004f) {
        val tone = .38f + .52f * brightness / opaque
        return CoverColors(Color(tone, tone, tone), Color(tone * .65f, tone * .65f, tone * .65f))
    }
    fun swatch(index: Int): Color {
        val peak = maxOf(reds[index], greens[index], blues[index])
        val floor = minOf(reds[index], greens[index], blues[index])
        val strength = (.16f + .84f * (peak - floor) / peak).coerceAtMost(.94f)
        val value = (.70f + .28f * peak / weights[index]).coerceAtMost(.98f)
        fun channel(v: Float) = value * (1f - strength * (peak - v) / (peak - floor))
        return Color(channel(reds[index]), channel(greens[index]), channel(blues[index]))
    }
    val other = weights.indices.filter {
        val gap = abs(it - first)
        min(gap, bins - gap) >= 3 && weights[it] >= weights[first] * .12f
    }.maxByOrNull { weights[it] }
    val primary = swatch(first)
    return CoverColors(primary, other?.let(::swatch) ?: primary.toward(Night, .35f))
}
