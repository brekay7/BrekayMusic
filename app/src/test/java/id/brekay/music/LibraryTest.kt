package id.brekay.music

import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class LibraryTest {
    @Test fun offlineIndexAndArtistHistory() {
        val ctx = ApplicationProvider.getApplicationContext<BrekayApp>()
        val library = Library(ctx)
        val song = mixes.first().songs.first()
        library.path(song).writeBytes(javaClass.getResource("/tone.wav")!!.readBytes())
        library.recordDownload(song,true)
        assertEquals(song,Library(ctx).downloaded.single())
        library.played(song)
        library.played(mixes.last().songs.first())
        library.played(song)
        assertEquals(song.artist,Library(ctx).topArtist)
        library.clearHistory()
        assertEquals("",Library(ctx).topArtist)
        library.path(song).delete()
        assertTrue(Library(ctx).downloaded.isEmpty())
    }
    @Test fun favoritesHistoryAndPrivacy() {
        val ctx = ApplicationProvider.getApplicationContext<BrekayApp>()
        val library = Library(ctx)
        val song = mixes.first().songs.first()
        library.toggle(song)
        assertTrue(Library(ctx).liked(song))
        library.toggle(song)
        assertFalse(Library(ctx).liked(song))
        library.played(song)
        library.played(song)
        library.enableHistory(false)
        library.played(mixes.last().songs.first())
        assertEquals(listOf(song), Library(ctx).recent)
        library.clearHistory()
        assertTrue(Library(ctx).recent.isEmpty())
    }
}
