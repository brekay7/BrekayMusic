package id.brekay.music

import android.graphics.Bitmap
import androidx.activity.ComponentActivity
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.core.view.drawToBitmap
import androidx.media3.exoplayer.ExoPlayer
import androidx.test.core.app.ApplicationProvider
import coil.Coil
import coil.ImageLoader
import coil.imageLoader
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicReference

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w412dp-h892dp-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class CoverFlowTest {
    @get:Rule val ui = createAndroidComposeRule<ComponentActivity>()

    private fun background(name: String): List<Int> {
        val dir = File("build/screens").apply { mkdirs() }
        val bmp = ui.runOnIdle {
            ui.activity.findViewById<android.view.View>(android.R.id.content).drawToBitmap()
        }
        File(dir, "$name.png").outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
        return listOf(bmp.getPixel(15, 16), bmp.getPixel(bmp.width - 20, bmp.height / 4),
            bmp.getPixel(15, bmp.height - 10)).also { bmp.recycle() }
    }

    @Test fun gradientsFollowTheLoadedCoverEvenWhenSkippingFromLyrics() {
        val ctx = ApplicationProvider.getApplicationContext<BrekayApp>()
        val library = Library(ctx)
        val playback = Playback()
        val songs = listOf(
            Song("Lampu Kota", "Brekay", "https://images.example/dance", "night", 208),
            Song("Pita Kenangan", "Brekay", "https://images.example/records", "day", 222),
            Song("Sampul Kosong", "Brekay", "", "empty", 222)
        )
        val requests = CopyOnWriteArrayList<String>()
        val loaded = AtomicReference<String>()
        val original = ctx.imageLoader
        // The real Coil pipeline gets bundled photos from a local interceptor.
        val http = OkHttpClient.Builder().addInterceptor { chain ->
            val path = chain.request().url.encodedPath
            requests.add(path)
            val id = when (path) {
                "/dance" -> R.drawable.dance
                "/records" -> R.drawable.nostalgia
                else -> error("Unexpected artwork")
            }
            val bytes = ctx.resources.openRawResource(id).use { it.readBytes() }
            Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1)
                .code(200).message("OK").body(bytes.toResponseBody("image/jpeg".toMediaType())).build()
        }.build()
        val loader = ImageLoader.Builder(ctx).okHttpClient(http).diskCache(null).build()
        Coil.setImageLoader(loader)
        val engine = ui.runOnIdle {
            library.toggle(songs.first())
            ExoPlayer.Builder(ctx).setUsePlatformDiagnostics(false).build().apply {
                setMediaItems(songs.map(Song::mediaItem), 0, 48_000L)
                playWhenReady = true
                playback.bind(this)
            }
        }
        val night = parseLyrics("""
            [00:15.00]Lewat jendela kereta
            [00:22.00]Kaca berembun lagi
            [00:31.00]Di bawah langit biru
            [00:38.00]Satu per satu menyala
            [00:47.00]Lampu kota menari
            [00:54.00]Di antara kita
            [01:01.00]Kita turun di mana?
            [01:08.00]Kau tertawa saja
            [01:15.00]Malam masih panjang
            [01:21.00]Dan rel terus bernyanyi
        """.trimIndent(), "").copy(source = "Brekay")
        val day = parseLyrics("""
            [00:19.00]Kau putar sisi kedua
            [00:25.00]Aku ikut bersuara
            [00:35.00]Di ujung ruang tamu
            [00:41.00]Sebuah lagu lama
            [00:47.00]Masih hafal namamu
            [00:55.00]Dan waktu terhenti
            [01:02.00]Sejenak di sini
            [01:09.00]Kaset kita berputar
            [01:14.00]Sampai penghujung hari
        """.trimIndent(), "").copy(source = "Brekay")
        try {
            ui.setContent {
                val song = playback.song!!
                val cover = rememberPlayingArtwork(song, true)
                SideEffect { loaded.set(if (cover.image == null) null else song.key) }
                FullPlayer(playback, library, {}, {}, artwork = cover) { track, _ ->
                    if (track == songs[0]) night else day
                }
            }
            ui.waitUntil(20000) { loaded.get() == "night" }
            ui.mainClock.advanceTimeBy(650L)
            val cold = background("PlayerDingin")
            assertEquals(3, cold.distinct().size)
            ui.onNodeWithText("Lirik").performClick()
            ui.onNodeWithText("Lampu kota menari").assertIsSelected()
            assertEquals(cold, background("LirikDingin"))
            ui.runOnIdle { engine.seekTo(1, 48_000L) }
            ui.onNodeWithText("Pita Kenangan").assertIsDisplayed()
            ui.waitUntil(20000) { loaded.get() == "day" }
            ui.mainClock.advanceTimeBy(650L)
            ui.onNodeWithText("Masih hafal namamu").assertIsSelected()
            val warm = background("LirikHangat")
            assertNotEquals(cold.first(), warm.first())
            ui.onNodeWithContentDescription("Tutup lirik").performClick()
            assertEquals(warm, background("PlayerHangat"))
            ui.runOnIdle { engine.seekTo(2, 0L) }
            ui.onNodeWithText("Sampul Kosong").assertIsDisplayed()
            ui.runOnIdle { assertNull(loaded.get()) }
            assertEquals(listOf("/dance", "/records"), requests.toList())
        } finally {
            ui.runOnIdle { playback.unbind(); engine.release() }
            Coil.setImageLoader(original)
            loader.shutdown()
        }
    }
}
