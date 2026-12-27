package id.brekay.music

import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.IOException

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class VersionFourteenTest {
    private val app get() = ApplicationProvider.getApplicationContext<BrekayApp>()
    private val episode = Song("Obrolan hari ini", "Studio", "", "abcdefghijk", 800, podcast = true)
    private open class Empty : MusicSource {
        override fun search(query: String) = emptyList<Song>()
        override fun searchPlaylists(query: String) = emptyList<Playlist>()
        override suspend fun playlistSongs(id: String) = emptyList<Song>()
        override fun audioStreams(song: Song) = emptyList<AudioVariant>()
    }

    @Test fun podcastInSearchAndClear() = runBlocking {
        val provider = object : Empty(), PodcastSource {
            override fun episodes(query: String): List<PodcastEpisode> {
                assertEquals("podcast obrolan", query)
                return List(2) { PodcastEpisode(episode, 500, 0) }
            }
        }
        val search = SongSearch(provider)
        search.edit("obrolan")
        search.submit("obrolan")
        assertEquals(episode, search.episodes.single().song)
        assertFalse(search.failed)
        assertEquals(episode, Song.decode(episode.encode()))
        assertFalse(Song.decode("""["lama","artis","","abcdefghijk",30]""").podcast)
        search.edit("")
        assertTrue(search.episodes.isEmpty())
    }

    @Test fun jawaHasFiftySongsWithOrWithoutData() {
        val fresh = PodcastEpisode(Song("Tes", "Denny Caknan", "jawa"), 7000, 550000)
        val mix = jawaMix(listOf(fresh, fresh), 30, 560000)
        assertEquals(fresh.song, mix.songs.first())
        assertEquals(50, mix.songs.distinctBy { it.identity() }.size)
        assertEquals(50, jawaMix(emptyList(), 30, 560000).songs.size)
        assertNotEquals(mix.songs, jawaMix(emptyList(), 31, 560000).songs)
        assertTrue(mixes.none { m -> m.songs.any { it.retired() } })
    }

    @Test fun outageDoesNotRemoveSongsAndMissingRecordingsAreRemembered() {
        val lib = app.library
        val song = Song("Tes tak ada", "Artis", "")
        val network = object : Empty() {
            override fun search(query: String): List<Song> = throw IOException("Offline")
        }
        assertThrows(IOException::class.java) { StreamResolver(network, lib).choices(song, AudioQuality.NORMAL) }
        assertTrue(lib.available.allowed(song))
        assertThrows(IOException::class.java) { StreamResolver(Empty(), lib).choices(song, AudioQuality.NORMAL) }
        assertFalse(Library(app).available.allowed(song))
        assertTrue(lib.available.allowed(song.copy(videoId = "abcdefghijk")))
        assertTrue(lib.available.allowed(song.copy(localUri = "content://a/b")))
    }

    @Test fun reportingIsOnByDefaultAndOptOutSurvivesRestart() {
        val lib = app.library
        assertNotNull(lib.statistics.key)
        lib.statistics.consent(true)
        val first = lib.statistics.key
        assertNotNull(first)
        assertEquals(first, Library(app).statistics.key)
        lib.statistics.consent(false)
        assertNull(Library(app).statistics.key)
        lib.statistics.consent(true)
        assertNotEquals(first, lib.statistics.key)
    }
}
