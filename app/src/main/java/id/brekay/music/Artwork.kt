package id.brekay.music

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.dp
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

// Paths are read-only after construction. Keep separate bounds for the much larger player art.
private val thumbnails = android.util.LruCache<Pair<Int, Float>, List<Path>>(64)
private val largeCovers = android.util.LruCache<Pair<Int, Float>, List<Path>>(2)

private fun fallbackPaths(code: Int, side: Float, full: Boolean): List<Path> {
    val cache = if (full) largeCovers else thumbnails
    val key = code to side
    cache.get(key)?.let { return it }
    val phase = (code % 360) * PI / 180
    val waves = 2 + (code / 1024 % 4)
    val count = if (full) 56 else 12
    val samples = if (full) 150 else 42
    val angles = DoubleArray(samples) { 2 * PI * it / samples }
    val x = DoubleArray(samples) { cos(angles[it]) }
    val y = DoubleArray(samples) { sin(angles[it]) }
    val paths = List(count) { i ->
        val f = i.toDouble() / count
        val cx = .50 + .12 * sin(PI * f * 2)
        val cy = .50 + .105 * cos(PI * f * 2 + phase)
        Path().apply {
            for (n in angles.indices) {
                val a = angles[n]
                val r = .285 + .068 * sin(waves * a + phase + 5 * f) + .025 * cos(2 * a - 4 * f)
                val px = side * (cx + r * x[n]).toFloat()
                val py = side * (cy + r * y[n]).toFloat()
                if (n == 0) moveTo(px, py) else lineTo(px, py)
            }
            close()
        }
    }
    cache.put(key, paths)
    return paths
}

// Keep neighboring tracks distinct even when several thumbnails are missing.
private val artworkInks = arrayOf(
    Color(0xFFC27DFF) to Color(0xFFFF6BBD),
    Color(0xFF598FFA) to Color(0xFFB9F5EB),
    Color(0xFFFF786E) to Color(0xFFFFBC7D),
    Color(0xFF765EFF) to Color(0xFF8BC1FE),
    Color(0xFF56CCAD) to Color(0xFFE6EC85),
    Color(0xFFFC7C96) to Color(0xFFF8B6E9),
    Color(0xFF985ACD) to Color(0xFFF99680)
)

// Original per-track placeholder, used only while the actual album image is unavailable.
@Composable
internal fun FallbackCover(song: Song, full: Boolean, modifier: Modifier) {
    val code = song.key.hashCode() and Int.MAX_VALUE
    val (start, end) = artworkInks[(code ushr 6) % artworkInks.size]
    Box(modifier.background(Black).drawWithCache {
            val side = size.minDimension
            val paths = fallbackPaths(code, side, full)
            val ink = Brush.linearGradient(listOf(White, start, end, White))
            val paper = Brush.linearGradient(listOf(start.copy(.50f), Black, end.copy(.42f)))
            val line = Stroke(width = side * if (full) .0021f else .009f)
            val glow = Brush.radialGradient(listOf(start.copy(.16f), Color.Transparent),
                center = Offset(side * .62f, side * .45f), radius = side * .52f)
            onDrawBehind {
                drawRect(paper)
                drawRect(glow)
                paths.forEach { drawPath(it, ink, alpha = .8f, style = line) }
            }
        }, Alignment.Center) {
        if (full) Glyph(R.drawable.mark, size = 32, tint = White)
    }
}
