@file:androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)

package id.brekay.music

import android.os.Looper
import androidx.media3.datasource.ByteArrayDataSource
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.io.IOException
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class VersionElevenTest {
    private val app get() = ApplicationProvider.getApplicationContext<BrekayApp>()

    @Test fun legacyDailyMixFollowsLocalDateWithoutMovingOrReplacingOtherLists() = runBlocking {
        val shelf = app.library.shelf
        val old = dailyMixes(emptyList(), 100)
        val manual = SavedPlaylist("mine:1", "Daily Mix 1", "Saya", "", old.first().songs.take(2))
        val web = manual.copy(id = "web:abc", art = "daily2")
        shelf.save(manual)
        old.forEach { shelf.save(it.playlist(100).copy(mixDay = null)) }
        shelf.save(web)
        val order = shelf.lists.map { it.id }
        val today = dailyForDate(105, emptyList(), shelf.lists)
        shelf.refreshDaily(105, today)
        assertEquals(order, shelf.lists.map { it.id })
        assertEquals(web, shelf.lists.first())
        assertEquals(manual, shelf.lists.last())
        for ((i, mix) in today.withIndex()) {
            assertNotEquals(old[i].songs, mix.songs)
            assertTrue(mix.playlist(105) in shelf.lists)
        }
        val reopened = Library(app).shelf
        assertEquals(shelf.lists, reopened.lists)
        val favorites = old.flatMap { it.songs }
        assertEquals(today, dailyForDate(105, favorites, reopened.lists))
        reopened.refreshDaily(105, dailyMixes(favorites, 105))
        assertEquals(shelf.lists, reopened.lists)
        val tomorrow = dailyForDate(106, favorites, reopened.lists)
        reopened.refreshDaily(106, tomorrow)
        assertTrue(Library(app).shelf.lists.containsAll(tomorrow.map { it.playlist(106) }))
    }

    private fun until(condition: () -> Boolean) {
        val start = System.nanoTime()
        while (!condition()) {
            shadowOf(Looper.getMainLooper()).idle()
            if (System.nanoTime() - start > 15_000_000_000) fail("Timed out waiting for transfers")
            Thread.sleep(5)
        }
    }

    private val payload = ByteArray(1024) { (it % 100).toByte() }

    @Test fun fiftyTracksSkipDuplicatesLocalFilesAndCompletedSongsAndRetryOnlyFailed() {
        val lib = app.library
        val tracks = mixes.first().songs.take(50)
        val previous = tracks.first()
        lib.path(previous).writeBytes(payload)
        lib.recordDownload(previous, true)
        val local = Song("Local", "Source", "", localUri = "content://music/1")
        val input = tracks + local + tracks.take(5)
        val attempts = AtomicInteger()
        val gate = CountDownLatch(1)
        val transfers = Transfers(lib, app.resolver) {
            val n = attempts.incrementAndGet()
            check(gate.await(10, TimeUnit.SECONDS))
            if (n == 4) throw IOException("unavailable")
            ByteArrayDataSource(payload)
        }
        transfers.startAll("a", "A", input)
        transfers.startAll("a", "A", input)
        until { attempts.get() >= 2 }
        assertEquals(2, attempts.get())
        assertEquals(49, transfers.states.size)
        assertEquals(50, transfers.batches.getValue("a").tracks.size)
        gate.countDown()
        until { transfers.batches.isEmpty() }
        assertEquals(49, attempts.get())
        assertEquals(49, lib.downloaded.size)
        assertEquals(1, transfers.failedKeys.size)
        assertTrue(transfers.states.values.single().failed)
        transfers.startAll("a", "A", input)
        until { transfers.batches.isEmpty() }
        assertEquals(50, attempts.get())
        assertTrue(transfers.states.isEmpty())
        assertEquals(tracks.toSet(), Library(app).downloaded.toSet())
        for (song in tracks) assertArrayEquals(payload, lib.path(song).readBytes())
        transfers.startAll("a", "A", input)
        assertTrue(transfers.batches.isEmpty())
    }

    @Test fun cancellingOnePlaylistLeavesSharedAndStandaloneJobsRunning() {
        val lib = app.library
        val tracks = mixes.last().songs.take(8)
        val gate = CountDownLatch(1)
        val opened = AtomicInteger()
        val transfers = Transfers(lib, app.resolver) {
            val reader = ByteArrayDataSource(payload)
            object : DataSource by reader {
                override fun open(dataSpec: DataSpec): Long {
                    opened.incrementAndGet()
                    check(gate.await(10, TimeUnit.SECONDS))
                    return reader.open(dataSpec)
                }
            }
        }
        transfers.startAll("a", "A", tracks)
        transfers.start(tracks[1])
        transfers.startAll("b", "B", tracks.takeLast(2))
        until { opened.get() == 2 }
        transfers.cancelAll("a")
        assertTrue("a" !in transfers.batches)
        assertTrue("b" in transfers.batches)
        gate.countDown()
        until { transfers.states.isEmpty() }
        assertTrue(transfers.batches.isEmpty())
        assertEquals((tracks.takeLast(2) + tracks[1]).toSet(), lib.downloaded.toSet())
        assertFalse(app.filesDir.listFiles().orEmpty().any { it.name.endsWith(".part") })
    }
}
