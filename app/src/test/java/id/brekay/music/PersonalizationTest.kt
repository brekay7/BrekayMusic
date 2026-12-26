package id.brekay.music

import androidx.test.core.app.ApplicationProvider
import org.json.JSONArray
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class PersonalizationTest {
    @Test fun weightsPersistAndHistoryResetsIndependentlyOfLikes() {
        val ctx = ApplicationProvider.getApplicationContext<BrekayApp>()
        val library = Library(ctx)
        val (popular, liked, last) = mixes.first().songs
        library.toggle(liked)
        repeat(9) { library.played(popular) }
        library.played(last)
        library.enableHistory(false)
        repeat(12) { library.played(last) }
        val restored = Library(ctx)
        assertEquals(9, restored.plays[popular.key])
        assertEquals(1, restored.plays[last.key])
        val ranked = rankSongs(restored)
        assertEquals(listOf(popular, liked, last), ranked)
        val newSong = Song("Contoh", popular.artist, "pop", videoId = "track")
        val mix = personalMix(ranked, listOf(popular.copy(videoId = "other"), newSong), 12)
        assertEquals(1, mix.songs.count { it.title == popular.title })
        assertTrue(mix.songs.contains(newSong))
        restored.clearHistory()
        assertTrue(Library(ctx).plays.isEmpty())
        assertEquals(listOf(liked), rankSongs(Library(ctx)))
        restored.toggle(liked)
        assertTrue(rankSongs(restored).isEmpty())
        assertTrue(personalMix(emptyList(), emptyList(), 12).songs.isNotEmpty())
    }

    @Test fun historyPriorToUpgradeAndCounterLimit() {
        val ctx = ApplicationProvider.getApplicationContext<BrekayApp>()
        val old = mixes.first().songs.first()
        ctx.getSharedPreferences("library", 0).edit()
            .putString("recent", JSONArray(listOf(old.encode())).toString()).apply()
        val library = Library(ctx)
        assertEquals(1, library.plays[old.key])
        repeat(61) { library.played(old.copy(title = "Lagu $it")) }
        val restored = Library(ctx)
        assertEquals(60, restored.plays.size)
        assertFalse(restored.plays.containsKey(old.key))
        assertEquals(restored.recent.map { it.key }.toSet(), restored.plays.keys)
    }

    @Test fun parseTimestampsGroupingOffsetAndSeek() {
        val parsed = parseLyrics("""
            [ar:Test]
            [offset:+200]
            [00:01.92][01:12.345]Satu
            [00:02.2]Dua
            [00:02.200]Tiga
            [00:11.11]
        """.trimIndent(), "")
        assertTrue(parsed.timed)
        assertEquals(listOf(1720L, 2000L, 72145L), parsed.lines.map { it.timeMs })
        assertEquals("Dua\nTiga", parsed.lines[1].text)
        assertEquals(-1, parsed.activeLine(0))
        assertEquals(0, parsed.activeLine(1720))
        assertEquals(1, parsed.activeLine(72144))
        assertEquals(2, parsed.activeLine(72145))
        val plain = parseLyrics("[bad time]", "Aa\n\nBb")
        assertFalse(plain.timed)
        assertEquals(-1, plain.activeLine(2000))
        assertEquals(2, plain.lines.size)
    }

    @Test fun chooseLyricsByArtistVersionAndDuration() {
        val song = Song("Lagu", "Zaim", "")
        val versions = JSONArray("""[
            {"trackName":"Lagu","artistName":"Lain","duration":200,"syncedLyrics":"[00:01]Keliru"},
            {"trackName":"Lagu panjang","artistName":"Zaim","duration":200,"syncedLyrics":"[00:01]Keliru"},
            {"trackName":"Lagu","artistName":"Zaim","duration":185,"plainLyrics":"Teks","syncedLyrics":null},
            {"trackName":"Lagu","artistName":"ZAIM","duration":201,"syncedLyrics":"[00:01]Cocok"}
        ]""")
        assertEquals("Cocok", selectLyrics(song, 200, versions)!!.lines.first().text)
        assertTrue(selectLyrics(song, 200, versions)!!.timed)
        assertFalse(selectLyrics(song, 220, versions)!!.timed)
        assertEquals("Teks", selectLyrics(song, 185, versions)!!.lines.first().text)
        assertNull(selectLyrics(song.copy(artist = "Tak ada"), 200, versions))
        val instrumental = JSONArray("""[{"trackName":"Lagu","artistName":"Zaim","instrumental":true}]""")
        assertTrue(selectLyrics(song, 0, instrumental)!!.instrumental)
    }
}
