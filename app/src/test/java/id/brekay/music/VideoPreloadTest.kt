@file:androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)

package id.brekay.music

import androidx.media3.common.C
import androidx.media3.common.ForwardingPlayer
import androidx.media3.datasource.ByteArrayDataSource
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.exoplayer.MediaExtractorCompat
import androidx.media3.extractor.DefaultExtractorsFactory
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.*
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.InterruptedIOException
import java.util.concurrent.atomic.AtomicInteger

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class VideoPreloadTest {
    private val app get() = ApplicationProvider.getApplicationContext<BrekayApp>()
    private val clip = ClipSound("clip", null, 1000)
    private val variant = VideoVariant(480, "memory://video.mp4", "memory://sound", clip = clip)
    private val bytes get() = javaClass.getResource("/bars-video.mp4")!!.readBytes()

    private fun counted(content: ByteArray, opens: AtomicInteger) = DataSource.Factory {
        val source = ByteArrayDataSource(content)
        object : DataSource by source {
            override fun open(dataSpec: DataSpec): Long {
                opens.incrementAndGet()
                return source.open(dataSpec)
            }
        }
    }

    private fun range(factory: DataSource.Factory, start: Int, count: Int, url: String = variant.video): ByteArray {
        val source = factory.createDataSource()
        val output = ByteArray(count)
        try {
            source.open(DataSpec.Builder().setUri(url).setPosition(start.toLong()).build())
            var used = 0
            while (used < count) {
                val size = source.read(output, used, count - used)
                check(size > 0)
                used += size
            }
            return output
        } finally { source.close() }
    }

    private fun assertFrame(source: DataSource.Factory, at: Long) {
        val extractor = MediaExtractorCompat(DefaultExtractorsFactory(), source)
        try {
            extractor.setDataSource(variant.video)
            extractor.selectTrack(0)
            extractor.seekTo(at * 1000, MediaExtractorCompat.SEEK_TO_PREVIOUS_SYNC)
            assertTrue(extractor.sampleTime in 0L..at * 1000L)
            assertTrue(extractor.sampleSize > 0)
            assertTrue(extractor.sampleFlags and C.BUFFER_FLAG_KEY_FRAME != 0)
            while (extractor.sampleTime < at * 1000 && extractor.advance()) { }
            assertTrue(extractor.sampleTime >= at * 1000)
        } finally { extractor.release() }
    }

    @Test fun videoPacketsAndKeyframeAreReadableWithoutOpeningTheNetwork() = runBlocking {
        val opens = AtomicInteger()
        val data = counted(bytes, opens)
        val window = VideoPreload(data, false, { false }, { true }, { 0L })
        window.fill(variant, 240)
        assertTrue(window.ready)
        assertTrue(window.fetched > 0)
        val before = opens.get()
        assertFrame(window.playback(variant, data), 240)
        assertEquals(before, opens.get())
        assertSame(data, window.playback(variant.copy(video = "memory://other"), data))
        window.stop()
        assertEquals(0, window.allocatedBytes)
    }

    @Test fun servicePreloadsInBackgroundAndReleasesOnSwitchOrDataSaver() = runBlocking {
        val song = Song("Test", "Lab", "", "audio", 1)
        val data = counted(bytes, AtomicInteger())
        val prep = VideoPreparation(this, app.videoSync, { listOf(variant) }, { _, _ -> null },
            preload = { VideoPreload(data, true, { true }, { true }, { 100L }) })
        prep.start(song, song.key, 1000, false)
        val window = requireNotNull(prep.ticket(song, song.key)?.video)
        try {
            withTimeout(5000) { while (!window.ready) delay(20) }
            assertTrue(window.allocatedBytes in 1..1024*1024)
            prep.start(song.copy(videoId = "next"), "next", 1000, false)
            assertEquals(0, window.allocatedBytes)
            assertNull(prep.ticket(song, song.key))
            prep.start(song, song.key, 1000, true)
            assertNull(prep.ticket(song, song.key))
        } finally { prep.clear() }
    }

    @Test fun pausedOrBufferingAudioGetsPriority() {
        val player = videoDecoder(app)
        try {
            var ahead = 1500L
            var playing = true
            val clock = object : ForwardingPlayer(player) {
                override fun getCurrentPosition() = 10_000L
                override fun getTotalBufferedDuration() = ahead
                override fun getBufferedPosition() = 10_000L + ahead
                override fun getDuration() = 90_000L
                override fun isPlaying() = playing
            }
            assertNull(preloadPosition(clock))
            ahead = 5000
            assertEquals(10_000L, preloadPosition(clock))
            playing = false
            assertNull(preloadPosition(clock))
        } finally { player.release() }
    }

    @Test fun foregroundTakesPriorityAndDoesNotLoadAnExtraAudioTrack() = runBlocking {
        val opens = AtomicInteger()
        val window = VideoPreload(counted(bytes, opens), false, { true }, { true }, { 0L })
        window.attach()
        window.fill(variant, 0)
        assertEquals(0, opens.get())
        window.detach()
        window.fill(variant, 0)
        assertTrue(opens.get() > 0)
        val muxed = variant.copy(audio = null, video = "memory://combined")
        assertEquals(variant, orderedVideo(listOf(muxed, variant), 480, videoOnly = true).first())
        assertEquals(muxed, orderedVideo(listOf(muxed, variant), 480).first())
        window.stop()
    }

    @Test fun dataLimitStopsOnlyPrefetchAndNeverTruncatesPlayback() {
        val content = ByteArray(100_000) { (it % 233).toByte() }
        val cache = VideoBuffer(variant.video, 32)
        val data = counted(content, AtomicInteger())
        val budget = VideoBuffer.Budget(20_000) { true }
        assertThrows(InterruptedIOException::class.java) { range(cache.factory(data, budget), 0, 60_000) }
        assertEquals(20_000, budget.used)
        assertArrayEquals(content, range(cache.factory(data), 0, content.size))
        assertArrayEquals(content.copyOfRange(19000, 20400), range(cache.factory(data), 19000, 1400))
    }

    @Test fun boundedPagesKeepTheHeaderAndNeverLeakGapsOrOtherUrls() {
        val content = ByteArray(3 * 1024 * 1024) { (it % 251).toByte() }
        val cache = VideoBuffer(variant.video, 32)
        val opens = AtomicInteger()
        val data = counted(content, opens)
        val writable = cache.factory(data, VideoBuffer.Budget(content.size) { true })
        range(writable, 0, 2 * 1024 * 1024)
        assertEquals(1024 * 1024, cache.allocatedBytes)
        val playback = cache.factory(data)
        val before = opens.get()
        assertArrayEquals(content.copyOfRange(0, 16000), range(playback, 0, 16000))
        assertEquals(before, opens.get())
        val start = 2 * 1024 * 1024
        range(writable, start + 800, 2000)
        range(writable, start + 14000, 3000)
        assertArrayEquals(content.copyOfRange(start, start + 20000), range(playback, start, 20000))
        val other = ByteArray(3000) { 55 }
        assertArrayEquals(other, range(cache.factory(counted(other, opens)), 0, other.size, "memory://other"))
        cache.discard()
        assertEquals(0, cache.allocatedBytes)
    }
}
