package id.brekay.music

import android.graphics.Bitmap
import android.graphics.Color as Argb
import androidx.compose.ui.graphics.luminance
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class CoverColorsTest {
    @Test fun dominantColorAndSecondHueAreTakenFromTheSameImage() {
        val pixels = IntArray(1000) {
            when {
                it < 450 -> 0xff1435ec.toInt()
                it < 700 -> 0xfffc8924.toInt()
                it < 800 -> Argb.WHITE
                else -> Argb.TRANSPARENT
            }
        }
        val colors = colorsFromPixels(pixels)
        assertTrue(colors.primary.blue > colors.primary.red * 2)
        assertTrue(colors.secondary.red > colors.secondary.blue * 2)
        assertEquals(colors, colorsFromPixels(pixels.reversedArray()))
    }

    @Test fun centerCropExcludesUnusedThumbnailEdges() {
        val photo = Bitmap.createBitmap(120, 40, Bitmap.Config.ARGB_8888)
        photo.eraseColor(Argb.RED)
        photo.setPixels(IntArray(1600) { Argb.GREEN }, 0, 40, 40, 0, 40, 40)
        val result = extractCoverColors(photo)
        assertTrue(result.primary.green > result.primary.red)
        assertTrue(result.secondary.green > result.secondary.red)
        assertFalse(photo.isRecycled)
        photo.recycle()
    }

    @Test fun transparentAndMonochromeCoversStayLegible() {
        assertEquals(BrekayColors, colorsFromPixels(IntArray(0)))
        assertEquals(BrekayColors, colorsFromPixels(IntArray(32) { Argb.TRANSPARENT }))
        val white = colorsFromPixels(IntArray(300) { Argb.WHITE })
        val black = colorsFromPixels(IntArray(300) { Argb.BLACK })
        assertTrue(white.top.luminance() > black.top.luminance())
        for (color in listOf(white, black)) {
            assertEquals(color.primary.red, color.primary.blue, 0.001f)
            assertTrue(1.05f / (color.top.luminance() + .05f) > 4.5f)
        }
    }

    @Test fun aBrightCoverCannotWashOutWhiteHeadingsOrBlackControls() {
        for (r in 0..255 step 17) for (g in 0..255 step 17) for (b in 0..255 step 17) {
            val colors = colorsFromPixels(intArrayOf(Argb.rgb(r, g, b)))
            assertTrue(1.05f / (colors.top.luminance() + .05f) >= 4.5f)
            assertTrue((colors.accent.luminance() + .05f) / .05f >= 4.5f)
            assertTrue((colors.secondaryAccent.luminance() + .05f) / .05f >= 4.5f)
        }
    }
}
