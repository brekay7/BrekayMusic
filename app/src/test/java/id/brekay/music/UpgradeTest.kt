package id.brekay.music

import androidx.media3.common.C
import androidx.media3.datasource.ByteArrayDataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.extractor.DefaultExtractorInput
import androidx.media3.extractor.flac.FlacExtractor
import androidx.media3.extractor.wav.WavExtractor
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class UpgradeTest {
    @Test fun oldFavoritesStillPlayAndCanBeRemoved() {
        val ctx = ApplicationProvider.getApplicationContext<BrekayApp>()
        val library = Library(ctx)
        val saved = mutableListOf<Song>()
        for (ext in listOf("flac", "wav")) {
            val bytes = javaClass.getResource("/tone.$ext")!!.readBytes()
            val kind = if (ext == "flac") "FLAC" else "WAV PCM"
            val song = Song("Test $kind", "Synth", "fokus", localUri = "content://documents/a.$ext",
                localFormat = kind, sampleRate = 44100)
            val item = song.mediaItem()
            assertEquals("content", item.localConfiguration!!.uri.scheme)
            assertEquals(song, Song.decode(item.mediaId))
            val data = ByteArrayDataSource(bytes)
            val length = data.open(DataSpec(item.localConfiguration!!.uri))
            val extractor = if (ext == "flac") FlacExtractor() else WavExtractor()
            assertTrue(extractor.sniff(DefaultExtractorInput(data, 0L, length)))
            data.close()
            extractor.release()
            saved.add(song)
            assertTrue(song.qualityLabel().endsWith("44.1 kHz"))
        }
        val prefs = ctx.getSharedPreferences("library", 0)
        prefs.edit().putString("files", org.json.JSONArray(saved.map { it.encode() }).toString()).apply()
        val first = saved.first()
        library.toggle(first)
        library.played(first)
        library.forgetFile(first)
        assertEquals(1, org.json.JSONArray(prefs.getString("files", "[]")).length())
        assertTrue(library.favorites.isEmpty())
        assertTrue(library.recent.isEmpty())
        assertFalse(Song.decode("""["Judul","Artis","pop","",0]""").isLocal)
    }

    @Test fun gaplessPreloadsAndKeepsContinuousPlayback() {
        val ctx = ApplicationProvider.getApplicationContext<BrekayApp>()
        val player = ExoPlayer.Builder(ctx).setUsePlatformDiagnostics(false).build()
        try {
            val library = Library(ctx)
            assertTrue(library.gapless)
            applyGapless(player, library.gapless)
            assertEquals(8_000_000L, player.preloadConfiguration.targetPreloadDurationUs)
            assertFalse(player.pauseAtEndOfMediaItems)
            library.setGaplessEnabled(false)
            applyGapless(player, Library(ctx).gapless)
            assertEquals(C.TIME_UNSET, player.preloadConfiguration.targetPreloadDurationUs)
        } finally { player.release() }
    }
}
