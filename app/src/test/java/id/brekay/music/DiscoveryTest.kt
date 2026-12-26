package id.brekay.music

import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.runBlocking
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class DiscoveryTest {
    private fun result(id: Long = 123, artist: String = "Artis", title: String = "Langit",
        length: Int = 183000, collection: String = "Cerita", date: String = "2023-11-12") =
        JSONObject().put("trackId", id).put("artistName", artist).put("trackName", title)
            .put("trackTimeMillis", length).put("collectionName", collection)
            .put("trackNumber", 8).put("trackCount", 8)
            .put("releaseDate", "${date}T12:00:00Z")

    @Test fun distinctVersionsAndPerformersAreNotInterchangeable() {
        val target = cleanTrack("Artis - Langit [Official Audio]", "Artis - Topic")
        val wrong = JSONArray().put(result(artist = "Artis lain")).put(result(title = "Langit (Remix)"))
            .put(result(collection = "Cerita (Live)")).put(result(length = 230000)).put(result(id = -3))
            .put(JSONObject()).put("unexpected")
        assertNull(selectSongFact(target, 185, wrong))
        assertNull(selectSongFact(TrackInfo("", ""), 185, wrong))
        val fact = requireNotNull(selectSongFact(target, 185, wrong.put(result())))
        assertTrue(fact.story.contains("menutup album “Cerita”"))
        assertTrue(fact.story.contains("12 November 2023"))
        assertEquals(123L, fact.trackId)
    }

    @Test fun releaseDatesAndSourceIdsArePairedWithoutInventingATrackNumber() {
        val target = TrackInfo("Langit", "Artis")
        val single = result(10, collection = "Langit - Single", date = "2023-03-01")
            .put("trackNumber", 1).put("trackCount", 1)
        val album = result(11).put("trackNumber", 15)
        val release = requireNotNull(selectSongFact(target, 0, JSONArray().put(album).put(single)))
        assertEquals(11L, release.trackId)
        assertEquals(10L, release.singleId)
        assertTrue(release.story.contains("1 Maret 2023"))
        assertTrue(release.story.contains("12 November 2023"))
        val noNumber = requireNotNull(selectSongFact(target, 0, JSONArray().put(album)))
        assertFalse(noNumber.story.contains("15"))
        assertFalse(noNumber.story.contains("menutup"))
        val only = requireNotNull(selectSongFact(target, 180, JSONArray().put(single)))
        assertTrue(only.story.contains("sebagai singel"))
    }

    @Test fun checkEveryBundledNoteAndNeverLookUpUnmatchedFilesOnline() = runBlocking {
        val res = ApplicationProvider.getApplicationContext<BrekayApp>().resources
        val songs = originalMixes.flatMap { it.songs }.associateBy { it.title to it.artist }
        val notes = res.openRawResource(R.raw.song_facts).bufferedReader().use { JSONArray(it.readText()) }
        assertEquals(songs.size, notes.length())
        val seen = mutableSetOf<Long>()
        for (index in 0 until notes.length()) {
            val item = notes.getJSONObject(index)
            val song = songs.getValue(item.getString("title") to item.getString("artist"))
            val local = song.copy(localUri = "content://music/$index")
            val seconds = item.getLong("seconds")
            assertTrue(seconds > 0)
            val fact = requireNotNull(FactCatalog.fetch(res, local, seconds)) { song.title }
            assertTrue(fact.trackId > 0 && fact.story.isNotBlank())
            assertEquals(item.getString("story"), fact.story)
            assertTrue(fact.source in listOf("Apple Music", "LRCLIB"))
            assertTrue(seen.add(fact.trackId))
            assertNull(FactCatalog.fetch(res, local, seconds + 20))
        }
        assertNull(FactCatalog.fetch(res, Song("Evaluasi", "Artis lain", "", localUri = "content://music/other"), 195))
    }

    @Test fun artistRowsAreFilteredByCreditAndKeepTheFirstCopy() {
        val first = Song("Evaluasi", "Hindia - Topic", "", "first")
        val collaboration = Song("Kolaborasi", "Rara Sekar & Hindia", "")
        val live = Song("Evaluasi (Live)", "HINDIA", "")
        val rows = artistTracks("Hindia", listOf(first, Song("Hindia - Evaluasi (Official Audio)", "HindiaVEVO", ""),
            Song("Bukan", "Hindia Tribute", ""), Song("Bukan", "Hindiawan", ""), collaboration, live))
        assertEquals(listOf(first, collaboration, live), rows)
        val band = Song("Pilihanku", "Maliq & D'Essentials", "")
        assertEquals("Maliq & D'Essentials", band.leadArtist())
        assertEquals(listOf(band), artistTracks(band.leadArtist(), listOf(first, band)))
        assertTrue(artistTracks("", listOf(first)).isEmpty())
    }
}
