@file:androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)

package id.brekay.music

import android.os.Looper
import androidx.media3.common.C
import androidx.media3.common.Timeline
import androidx.media3.datasource.ByteArrayDataSource
import androidx.media3.datasource.DataSource
import androidx.media3.exoplayer.LoadingInfo
import androidx.media3.exoplayer.analytics.PlayerId
import androidx.media3.exoplayer.source.MediaPeriod
import androidx.media3.exoplayer.source.MediaSource
import androidx.media3.exoplayer.upstream.DefaultAllocator
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.util.concurrent.TimeUnit

// The test pattern contains a second of synthetic color bars with a silent AAC track.
// No player request or media byte leaves the test process.
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class VideoPipelineTest {
    @Test fun extractorChoosesVideoForMusicAndPodcast() {
        val source = YoutubeMusicSource(SourceTest.Fixtures())
        val song = Song("Tijd Loopt", "Fresku", "", "VWySSadZhXs", 242L)
        for (item in listOf(song, song.copy(podcast = true))) {
            val tracks = source.clips(item)
            val sound = requireNotNull(tracks.first().clip)
            assertEquals(item.videoId, sound.id)
            assertTrue(sound.url.orEmpty().contains("itag=140"))
            assertTrue(tracks.all { it.clip == sound })
            val subtitles = tracks.first().captions
            assertTrue(subtitles.single().automatic)
            assertTrue(subtitles.single().url.contains("fmt=vtt"))
            assertTrue(tracks.all { it.captions == subtitles })
            assertTrue("Missing multiplexed video: $tracks", tracks.any { it.height == 360 && it.audio == null })
            assertTrue("Missing paired video: $tracks", tracks.any { it.height == 720 && it.audio?.contains("itag=140") == true })
        }
    }

    @Test fun combinedFileContainsVideoAndSound() = checkTracks(VideoVariant(360, "bars.mp4"))

    @Test fun separateFilesHaveBothTracksAfterMerge() =
        checkTracks(VideoVariant(720, "bars-video.mp4", "bars-audio.m4a"))

    @Test fun sharedPlaybackNeverRequestsASecondAudioStream() =
        checkTracks(VideoVariant(720, "bars-video.mp4", "missing-audio.m4a"), includeAudio = false)

    private fun checkTracks(variant: VideoVariant, includeAudio: Boolean = true) {
        val data = DataSource.Factory {
            ByteArrayDataSource { uri -> requireNotNull(javaClass.getResource("/$uri")).readBytes() }
        }
        val source = variant.mediaSource(data, includeAudio)
        var timeline: Timeline? = null
        val caller = MediaSource.MediaSourceCaller { _, next -> timeline = next }
        source.prepareSource(caller, null, PlayerId.UNSET)
        val loop = shadowOf(Looper.getMainLooper())
        val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(12)
        fun await(ready: () -> Boolean) {
            while (!ready() && System.nanoTime() < deadline) {
                loop.idleFor(20, TimeUnit.MILLISECONDS)
                Thread.sleep(5)
            }
            assertTrue(ready())
        }
        try {
            await { timeline?.periodCount == 1 }
            val id = MediaSource.MediaPeriodId(requireNotNull(timeline).getUidOfPeriod(0))
            val period = source.createPeriod(id, DefaultAllocator(true, 65536), 0L)
            try {
                var prepared = false
                period.prepare(object : MediaPeriod.Callback {
                    override fun onPrepared(mediaPeriod: MediaPeriod) { prepared = true }
                    override fun onContinueLoadingRequested(source: MediaPeriod) {
                        if (!prepared) source.continueLoading(LoadingInfo.Builder().setPlaybackPositionUs(0).build())
                    }
                }, 0)
                await { period.maybeThrowPrepareError(); prepared }
                val groups = period.trackGroups
                val types = (0 until groups.length).map { groups[it].type }.toSet()
                val expected = if (includeAudio) setOf(C.TRACK_TYPE_VIDEO, C.TRACK_TYPE_AUDIO)
                    else setOf(C.TRACK_TYPE_VIDEO)
                assertEquals(expected, types)
            } finally { source.releasePeriod(period) }
        } finally { source.releaseSource(caller) }
    }
}
