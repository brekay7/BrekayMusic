@file:androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)

package id.brekay.music

import android.content.SharedPreferences
import android.media.MediaFormat
import androidx.media3.common.Player
import androidx.media3.datasource.DataSource
import androidx.media3.exoplayer.MediaExtractorCompat
import androidx.media3.extractor.DefaultExtractorsFactory
import kotlinx.coroutines.*

internal fun preloadPosition(player: Player): Long? {
    if (!player.isPlaying || player.playerError != null) return null
    if (player.totalBufferedDuration < 4000 && (player.duration <= 0 || player.bufferedPosition < player.duration))
        return null
    return player.currentPosition.coerceAtLeast(0)
}

// One rolling window of compressed packets, never a second player, surface or video codec.
internal class VideoPreload(
    private val data: DataSource.Factory,
    private val lowRam: Boolean,
    private val metered: () -> Boolean,
    private val visible: () -> Boolean,
    private val songPosition: () -> Long?
) {
    private var buffer: VideoBuffer? = null
    private var uri: String? = null
    private var worker: Job? = null
    @Volatile private var viewers = 0
    private var from = -1L
    private var through = -1L
    private var failures = 0
    var fetched = 0
        private set
    val ready get() = through > from && buffer != null
    val allocatedBytes get() = buffer?.allocatedBytes ?: 0

    fun attach() { viewers++ }
    fun detach() { viewers = (viewers - 1).coerceAtLeast(0) }

    fun playback(variant: VideoVariant, upstream: DataSource.Factory): DataSource.Factory =
        if (variant.video == uri) buffer?.factory(upstream) ?: upstream else upstream

    fun stop() {
        worker?.cancel()
        worker = null
        buffer?.discard()
        buffer = null
    }

    fun start(scope: CoroutineScope, ticket: VideoPreparation.Ticket, prefs: SharedPreferences) {
        worker = scope.launch {
            val pick = orderedVideo(ticket.variants(), videoTarget(), videoOnly = true).firstOrNull()
                ?: return@launch
            val pair = syncPair(ticket.recordingId, pick.clip)
            while (isActive && failures < 2 && fetched < 6 * MIB) {
                if (viewers == 0 && (fetched == 0 || visible())) {
                    val at = songPosition()
                    if (at != null) {
                        val offset = pair?.let { prefs.getLong(it, 0L) } ?: 0L
                        fill(pick, (at + offset).coerceAtLeast(0L))
                    }
                }
                delay(if (viewers > 0 || !visible()) 2000 else 900)
            }
        }
    }

    // Read just the preceding keyframe and a few seconds after the mapped position.
    // A seek, skipped silence or a newly discovered intro may move the window.
    internal suspend fun fill(variant: VideoVariant, at: Long) {
        if (viewers > 0 || (at >= from && through - at > 1800)) return
        val limit = if (metered()) 2 * MIB else 6 * MIB
        if (fetched >= limit) return
        if (uri != variant.video) {
            buffer?.discard()
            buffer = VideoBuffer(variant.video, if (lowRam) 32 else 64)
            uri = variant.video
        }
        val cache = buffer ?: return
        val budget = VideoBuffer.Budget(minOf(limit - fetched, if (lowRam) MIB / 2 else MIB)) { viewers == 0 }
        try {
            val last = runInterruptible(Dispatchers.IO) {
                readWindow(variant.video, cache.factory(data, budget), at, if (lowRam) 4200 else 6500)
            }
            if (last > at) {
                from = at
                through = last
                failures = 0
            } else if (viewers == 0) failures++
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            if (viewers == 0) failures++
        } finally {
            fetched += budget.used
        }
    }

    private fun readWindow(url: String, source: DataSource.Factory, at: Long, ahead: Long): Long {
        val extractor = MediaExtractorCompat(DefaultExtractorsFactory(), source)
        try {
            extractor.setDataSource(url)
            val video = (0 until extractor.trackCount).firstOrNull {
                extractor.getTrackFormat(it).getString(MediaFormat.KEY_MIME)?.startsWith("video/") == true
            } ?: return -1L
            extractor.selectTrack(video)
            if (at > 0) extractor.seekTo(at * 1000, MediaExtractorCompat.SEEK_TO_PREVIOUS_SYNC)
            var last = -1L
            repeat(480) {
                if (viewers > 0 || Thread.currentThread().isInterrupted) return last
                val time = extractor.sampleTime
                if (time < 0) return last
                last = maxOf(last, time / 1000)
                if (last >= at + ahead || !extractor.advance()) return last
            }
            return last
        } finally { extractor.release() }
    }

    private companion object { const val MIB = 1024 * 1024 }
}
