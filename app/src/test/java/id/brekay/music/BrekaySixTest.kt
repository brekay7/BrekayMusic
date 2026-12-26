@file:androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)

package id.brekay.music

import androidx.media3.datasource.ByteArrayDataSource
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.IOException

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class BrekaySixTest {
    private val testSong = Song("Dini Hari", "Jendela Kota", "", "original000", 214)
    private fun stream(rate: Int) = AudioVariant("https://audio.googlevideo.com/$rate", rate, rate)
    private val levels = listOf(128, 64, 96, 176).map(::stream)

    private open class Catalog : MusicSource {
        override fun search(query: String) = emptyList<Song>()
        override fun searchPlaylists(query: String) = emptyList<Playlist>()
        override suspend fun playlistSongs(id: String) = emptyList<Song>()
        override fun audioStreams(song: Song) = emptyList<AudioVariant>()
    }

    @Test fun qualityAndFallbackWithStableSeeks() {
        assertEquals(listOf(64, 96, 128, 176), AudioQuality.entries.map { orderedAudio(levels, it).first().kbps })
        assertTrue(orderedAudio(listOf(AudioVariant("http://untrusted.example", 2000, 1)), AudioQuality.HIGH).isEmpty())
        val source = object : Catalog() {
            override fun audioStreams(song: Song) = levels
        }
        val library = Library(ApplicationProvider.getApplicationContext<BrekayApp>())
        val attempts = mutableListOf<String>()
        val delegate = ByteArrayDataSource(ByteArray(4096))
        val upstream = object : DataSource by delegate {
            override fun open(dataSpec: DataSpec): Long {
                val rate = dataSpec.uri.lastPathSegment!!
                attempts += rate
                if (rate == "176") throw IOException("unavailable")
                return delegate.open(dataSpec)
            }
        }
        val data = MusicDataSource(upstream, StreamResolver(source, library), false)
        val spec = DataSpec(testSong.mediaItem().localConfiguration!!.uri)
        assertEquals(4096L, data.open(spec))
        data.close()
        library.chooseQuality(AudioQuality.LOW)
        assertEquals(3996L, data.open(spec.subrange(100)))
        data.close()
        assertEquals(4096L, data.open(spec))
        data.close()
        assertEquals(listOf("176", "128", "128", "64"), attempts)
    }

    @Test fun alternateRecordingMustMatchDurationArtistAndTitle() {
        val catalog = object : Catalog() {
            override fun search(query: String) = listOf(
                testSong, testSong.copy(videoId = "wrongartist", artist = "Different"),
                testSong.copy(videoId = "wronglength", seconds = 600),
                testSong.copy(videoId = "wrong_title", title = "Remix"),
                testSong.copy(videoId = "sameversion"))
            override fun audioStreams(song: Song) = if (song.videoId == "sameversion") levels else emptyList()
        }
        val resolver = StreamResolver(catalog, Library(ApplicationProvider.getApplicationContext<BrekayApp>()))
        assertEquals("sameversion", resolver.choices(testSong, AudioQuality.NORMAL).id)
    }

    @Test fun allMixesAndSavedPlaylists() {
        val ctx = ApplicationProvider.getApplicationContext<BrekayApp>()
        assertEquals(9, mixes.size)
        for (mix in mixes) {
            assertTrue(mix.songs.size >= 50)
            assertEquals(mix.songs.size, mix.songs.distinctBy { it.identity() }.size)
        }
        val entry = SavedPlaylist("mix:pop", "Pop Santai", "Brekay", "pop", mixes[1].songs)
        val shelf = Library(ctx).shelf
        shelf.save(entry)
        shelf.save(entry)
        assertEquals(entry, Library(ctx).shelf.lists.single())
        shelf.remove(entry.id)
        assertTrue(Library(ctx).shelf.lists.isEmpty())
    }

    @Test fun automaticQueueHasNoDuplicatesOrUnrelatedSearchHits() {
        val seed = mixes[0].songs.first()
        val hits = listOf(seed.copy(videoId = "alternative"), seed.copy(title = "Besok"),
            testSong, seed.copy(title = "Besok", videoId = "copy"))
        val result = relatedQueue(seed, hits, null)
        assertEquals("Besok", result.first().title)
        assertFalse(testSong in result)
        assertFalse(result.any { it.identity() == seed.identity() })
        assertEquals(result.size, result.distinctBy { it.identity() }.size)
        assertTrue(result.size >= 10)
    }

    @Test fun fadeOnlyUsesEdgesAndHandlesUnknownDuration() {
        assertEquals(0f, fadeGain(0, 5000, 1000))
        assertEquals(1f, fadeGain(2500, 5000, 1000))
        assertEquals(1f, fadeGain(0, 5000, 0))
        assertEquals(0f, fadeGain(5000, 5000, 1000))
        assertEquals(fadeGain(100, 5000, 1000), fadeGain(4900, 5000, 1000))
        assertTrue(fadeGain(150, -1, 1000) in .1f..0.4f)
        assertTrue(fadeGain(100, 1000, 1200) < fadeGain(300, 1000, 1200))
    }
}
