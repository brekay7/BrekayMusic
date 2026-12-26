package id.brekay.music

import org.junit.Assert.*
import org.junit.Test

class MixTenTest {
    @Test fun allBrekayListsHaveFiftyDifferentTracks() {
        val personal = personalMix(emptyList(), emptyList(), 0L)
        val all = mixes + dailyMixes(emptyList(), 0L) + hitMixes(emptyList(), 0L) + personal
        assertEquals(19, all.distinctBy { it.art }.size)
        for (entry in all) {
            assertTrue(entry.name, entry.songs.size >= 50)
            assertEquals(entry.name, entry.songs.size, entry.songs.distinctBy { it.key }.size)
            assertEquals(entry.name, entry.songs.size, entry.songs.distinctBy { it.identity() }.size)
        }
        assertEquals(50, personalMix(personal.songs, personal.songs, 1).songs.size)
    }

    @Test fun dailyCategoriesRotateAndFavorKnownArtistsWithinGenre() {
        val favorite = mixes.first().songs.first()
        val day = dailyMixes(listOf(favorite), 30)
        assertEquals((1..6).map { "Daily Mix $it" }, day.map { it.name })
        assertEquals(6, day.map { it.category }.toSet().size)
        assertEquals(favorite, day.first().songs.first())
        assertEquals(day, dailyMixes(listOf(favorite), 30))
        val tomorrow = dailyMixes(listOf(favorite), 31)
        for ((i, list) in day.withIndex()) {
            assertNotEquals(list.songs.toSet(), tomorrow[i].songs.toSet())
            assertEquals(50, list.songs.size)
        }
        assertTrue(day.last().songs.all { it.artwork == "fokus" })
        assertTrue(dailyMixes(mixes.flatMap { it.songs }, 32).all { it.songs.size == 50 })
    }

    @Test fun partialChartsAndDuplicatesStillProduceFullPlaylists() {
        val top = Song("Baru", "Penyanyi", "cover")
        val hits = hitMixes(listOf(top, top) + viralSongs, 9)
        assertEquals(listOf("Lagi Viral", "Mega Hit Mix", "Hot Hits Indonesia"), hits.map { it.name })
        assertTrue(hits.all { it.songs.distinctBy { track -> track.identity() }.size == 50 })
        assertTrue(top in hits.first().songs)
        assertEquals(top, hits.last().songs.first())
    }

    @Test fun recommendationsExcludeAlternateCopiesOfSeed() {
        val seed = Song("Evaluasi", "Hindia - Topic", "", videoId = "recording")
        val tracks = relatedQueue(seed, listOf(seed, mixes.first().songs.first()), null)
        assertTrue(tracks.isNotEmpty())
        assertFalse(tracks.any { it.title == "Evaluasi" })
        assertEquals("Hindia", tracks.first().artist)
    }
}
