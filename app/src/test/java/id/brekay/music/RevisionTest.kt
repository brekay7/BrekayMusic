@file:androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)

package id.brekay.music

import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.datasource.ByteArrayDataSource
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.ByteOrder

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class RevisionTest {
    private val song = Song("TULUS - Monokrom (Official Music Video)", "Tulus - Topic", "pop")

    @Test fun cleanIndonesianTitleAndFindSyncedVersion() = runBlocking {
        assertEquals(TrackInfo("Monokrom", "Tulus"), cleanTrack(song.title, song.artist))
        assertEquals("Monokrom", cleanTrack("Monokrom | Official Lyric Video", "Tulus").title)
        assertEquals("Terlalu Lama", cleanTrack("Terlalu Lama [Lirik]", "Pagi").title)
        val calls = mutableListOf<String>()
        val found = LyricsCatalog.lookup(song, 200) { url ->
            calls.add(url.host)
            if (calls.size == 1) {
                assertEquals("Monokrom", url.queryParameter("track_name"))
                assertEquals("Tulus", url.queryParameter("artist_name"))
                "[]"
            } else {
                assertEquals("Monokrom Tulus", url.queryParameter("q"))
                """[{"artistName":"TULUS","trackName":"Tulus - Monokrom","duration":200,"syncedLyrics":"[00:02]Contoh"}]"""
            }
        }
        assertEquals(listOf("lrclib.net", "lrclib.net"), calls)
        assertTrue(found!!.timed)
    }

    @Test fun fallbackWhenFirstProviderIsUnavailable() = runBlocking {
        val found = LyricsCatalog.lookup(song, 180) { url ->
            if (url.host == "lrclib.net") throw IOException("offline")
            assertEquals("api.lyrics.ovh", url.host)
            assertEquals(listOf("v1", "Tulus", "Monokrom"), url.pathSegments)
            """{"lyrics":"Satu\nDua"}"""
        }
        assertEquals("lyrics.ovh", found?.source)
        assertEquals(2, found?.lines?.size)
        assertFalse(found!!.timed)
        assertNull(LyricsCatalog.lookup(song, 180) { null })
    }

    @Test fun labelUploadsAndFeaturing() = runBlocking {
        val found = LyricsCatalog.lookup(Song("Pagi - Suara (Official Video)", "Musica Studios", ""), 0) {
            """[{"artistName":"Pagi feat. Sore","trackName":"Suara","plainLyrics":"Uji"}]"""
        }
        assertEquals("Uji", found?.lines?.single()?.text)
    }

    @Test fun updatesKnownAndUnknownTotalsAndRejectsShortReads() = runBlocking {
        val ctx = ApplicationProvider.getApplicationContext<BrekayApp>()
        val temp = File(ctx.cacheDir, "download-test.part")
        val data = ByteArray(180000) { (it % 123).toByte() }
        val updates = mutableListOf<Transfer>()
        fun input(length: Long): DataSource {
            val reader = ByteArrayDataSource(data)
            return object : DataSource by reader {
                override fun open(dataSpec: DataSpec): Long {
                    reader.open(dataSpec)
                    return length
                }
            }
        }
        try {
            fetchAudio(song, input(data.size.toLong()), temp) { updates.add(it) }
            assertEquals(0f, updates.first().fraction)
            assertEquals(1f, updates.last().fraction)
            assertArrayEquals(data, temp.readBytes())
            updates.clear()
            fetchAudio(song, input(-1L), temp) { updates.add(it) }
            assertNull(updates.first().fraction)
            assertEquals(1f, updates.last().fraction)
            assertEquals(.5f, Transfer(song, 250_000, 500_000).fraction)
            try {
                fetchAudio(song, input(data.size + 500L), temp) {}
                fail("A truncated transfer cannot be marked complete")
            } catch (_: IOException) { }
        } finally { temp.delete() }
        Unit
    }

    @Test fun silenceProcessorKeepsShortPausesAndSoftMusic() {
        val sampleRate = 48000
        fun skipped(ms: Int, peak: Int, channels: Int): Long {
            val processor = musicSilenceProcessor()
            processor.setEnabled(true)
            processor.configure(AudioProcessor.AudioFormat(sampleRate, channels, C.ENCODING_PCM_16BIT))
            processor.flush()
            val frames = sampleRate * ms / 1000
            val data = ByteBuffer.allocateDirect(frames * channels * 2).order(ByteOrder.nativeOrder())
            repeat(frames) { i ->
                repeat(channels) { data.putShort((peak * kotlin.math.sin(i * .04)).toInt().toShort()) }
            }
            data.flip()
            var outputBytes = 0
            while (data.hasRemaining()) {
                processor.queueInput(data)
                outputBytes += processor.output.remaining()
            }
            processor.queueEndOfStream()
            outputBytes += processor.output.remaining()
            assertEquals(frames.toLong(), outputBytes / (channels * 2) + processor.skippedFrames)
            return processor.skippedFrames
        }
        for (channels in 1..2) {
            assertEquals(0L, skipped(350, 0, channels))
            assertEquals(0L, skipped(2200, 240, channels))
            assertTrue(skipped(4500, 0, channels) > sampleRate * 3.5)
        }
    }

    @Test fun freshPicksOnRotationWithoutNetwork() {
        val first = choosePicks(emptyList(), emptyList(), mixes, emptyList(), 7)
        val second = choosePicks(emptyList(), emptyList(), mixes, first, 8)
        assertEquals(9, second.size)
        assertEquals(9, second.distinctBy { it.key }.size)
        assertTrue(first.intersect(second.toSet()).isEmpty())
        val online = Song("Baru", "Contoh", "online", "id1")
        assertTrue(online in choosePicks(emptyList(), listOf(online), mixes, first, 8))
    }
}
