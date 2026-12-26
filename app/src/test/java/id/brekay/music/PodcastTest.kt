package id.brekay.music

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.schabi.newpipe.extractor.stream.ContentAvailability
import org.schabi.newpipe.extractor.stream.StreamInfoItem
import org.schabi.newpipe.extractor.stream.StreamType

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class PodcastTest {
    private val app get() = ApplicationProvider.getApplicationContext<BrekayApp>()
    private val day = 86_400_000L
    private val now = 1_788_720_000_000L
    private val latest = PodcastEpisode(Song("Episode terbaru", "Studio", "", "abc123def45", 3600, podcast = true), 50_000, now)

    @Test fun onlyAvailableLongVideosBecomeEpisodesEvenWhenCoverAbsent() {
        val item = StreamInfoItem(0, "https://www.youtube.com/watch?v=abc123def45&list=id",
            "Episode terbaru", StreamType.VIDEO_STREAM).apply {
                uploaderName = "Studio"
                duration = 3600
                viewCount = 50_000
            }
        val episode = requireNotNull(item.toEpisode())
        assertEquals("https://i.ytimg.com/vi/abc123def45/hqdefault.jpg", episode.song.artwork)
        assertEquals(latest.song, episode.song.copy(artwork = ""))
        item.duration = 80
        assertNull(item.toEpisode())
        item.duration = 3500
        item.contentAvailability = ContentAvailability.MEMBERSHIP
        assertNull(item.toEpisode())
    }

    @Test fun rankingBalancesViewsAndRecencyExcludingOldOrDuplicateEntries() {
        val older = latest.copy(song = latest.song.copy(videoId = "abc123def46"), views = 500_000, published = now - 25 * day)
        val oldest = older.copy(song = latest.song.copy(videoId = "abc123def47"), views = 50_000_000, published = now - 31 * day)
        val popular = latest.copy(song = latest.song.copy(videoId = "abc123def48"), views = 800_000)
        assertEquals(listOf(popular, latest, older), rankEpisodes(listOf(older, oldest, latest, latest, popular), now))
    }

    @Test fun perGenreCacheSurvivesFailedRefreshAndExpires() {
        var response = listOf(latest)
        val source = object : PodcastSource {
            override fun episodes(query: String): List<PodcastEpisode> {
                assertTrue(query.contains("komedi"))
                if (response.isNotEmpty()) assertTrue(query.contains("after:"))
                return response
            }
        }
        val store = PodcastStore(app.getSharedPreferences("podcast_test", 0), source)
        val genre = PodcastGenre.COMEDY
        store.refresh(genre, now)
        assertNull(store.cached(PodcastGenre.HORROR, now))
        assertEquals(PodcastFeed(response), store.cached(genre, now + 100L))
        response = emptyList()
        assertNull(store.refresh(genre, now + day))
        assertEquals(PodcastFeed(listOf(latest), true), store.cached(genre, now + day))
        assertNull(store.cached(genre, now + day * 8))
    }
}

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w393dp-h850dp-port-xhdpi")
class PodcastScreenTest {
    @get:Rule val ui = createAndroidComposeRule<ComponentActivity>()
    @Test fun dataSaverWaitsForExplicitLoadAndGenreChangesNeverLeakOtherResults() {
        val app = ApplicationProvider.getApplicationContext<BrekayApp>()
        app.library.saveData(true)
        val calls = java.util.concurrent.atomic.AtomicInteger()
        val provider = object : MusicSource, PodcastSource {
            override fun search(query: String) = emptyList<Song>()
            override fun searchPlaylists(query: String) = emptyList<Playlist>()
            override suspend fun playlistSongs(id: String) = emptyList<Song>()
            override fun audioStreams(song: Song) = error("Unexpected audio request")
            override fun episodes(query: String): List<PodcastEpisode> {
                calls.incrementAndGet()
                val title = if (query.contains("komedi")) "Episode lucu" else "Episode pilihan"
                val song = Song(title, "Studio", "", "abc123def45", 3900)
                return listOf(PodcastEpisode(song, 20_000, System.currentTimeMillis() - 3_600_000L))
            }
        }
        val actions = SongActions(app.library, Playback()) {}
        ui.setContent { PodcastShelf(provider, actions) }
        fun open(title: String) {
            ui.waitUntil(12_000) { ui.onAllNodesWithText("Muat podcast").fetchSemanticsNodes().isNotEmpty() }
            ui.onNodeWithText("Muat podcast").performClick()
            ui.waitUntil(12_000) { ui.onAllNodesWithText(title).fetchSemanticsNodes().isNotEmpty() }
            ui.onNodeWithText("Tonton").assertIsDisplayed()
            ui.onNodeWithText("Dengarkan").assertIsDisplayed()
        }
        ui.waitForIdle()
        assertEquals(0, calls.get())
        open("Episode pilihan")
        ui.onNodeWithText("Komedi").performClick()
        open("Episode lucu")
        ui.onNodeWithText("Episode pilihan").assertDoesNotExist()
        assertEquals(2, calls.get())
    }
}
