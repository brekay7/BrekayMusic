package id.brekay.music

import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class CaptionTest {
    @Test fun indonesianTracksComeFirstAndOnlyTimedTextIsAccepted() {
        val auto = CaptionTrack("id", "https://www.youtube.com/api/timedtext?v=one", true)
        val manual = auto.copy(automatic = false)
        val english = manual.copy(language = "en")
        val options = listOf(english, auto, manual, auto,
            auto.copy(url = "https://youtube.com.example.org/api/timedtext", language = "es"),
            auto.copy(url = "http://www.youtube.com/api/timedtext", language = "de"),
            auto.copy(url = "https://youtube.com/other", language = "fr"))
        assertEquals(listOf(manual, auto, english), captionChoices(options))
        assertTrue(auto.label.contains("otomatis"))
    }

    @Test fun timingAndSeekUseActualVideoPosition() {
        val vtt = """
            WEBVTT

            00:00:00.200 --> 00:00:01.400
            <b>Halo</b> &amp; selamat datang

            00:00:01.450 --> 00:00:03.000
            Ini <00:00:02.100><c>contoh.</c>
        """.trimIndent()
        val captions = parseCaptions(vtt.toByteArray())
        assertNull(captions.lineAt(199))
        assertEquals("Halo & selamat datang", captions.lineAt(200))
        assertEquals("Ini contoh.", captions.lineAt(2200))
        assertNull(captions.lineAt(3000))
        assertNull(captions.lineAt(1400))
        assertEquals("Halo & selamat datang", captions.lineAt(1000))
        assertNull(emptyList<CaptionLine>().lineAt(3))
    }
}
