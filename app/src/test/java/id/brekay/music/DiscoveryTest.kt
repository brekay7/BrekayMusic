package id.brekay.music

import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class DiscoveryTest {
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
