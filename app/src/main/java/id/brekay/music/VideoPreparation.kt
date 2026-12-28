package id.brekay.music

import android.content.SharedPreferences
import android.os.SystemClock
import androidx.core.content.edit
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.runInterruptible
import kotlinx.coroutines.withTimeoutOrNull

internal fun syncPair(recordingId: String?, clip: ClipSound?): String? =
    if (recordingId != null && clip != null && recordingId != clip.id) "$recordingId/${clip.id}" else null

internal fun ClipSound.durationDelta(songMs: Long) =
    if (songMs > 0 && durationMs > 0) durationMs - songMs else 0L

internal suspend fun loadVideoOptions(song: Song, load: (Song) -> List<VideoVariant>): List<VideoVariant> =
    withTimeoutOrNull(25_000) {
        try {
            runInterruptible(Dispatchers.IO) { load(song) }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            emptyList()
        }
    }.orEmpty()

// The service owns both jobs. Opening or closing the cover must not restart them.
// All changes to the current ticket and sync preferences happen on the main looper.
internal class VideoPreparation(
    private val scope: CoroutineScope,
    private val prefs: SharedPreferences,
    private val load: (Song) -> List<VideoVariant>,
    private val measure: suspend (url: String, durationDelta: Long) -> Long?,
    private val now: () -> Long = SystemClock::elapsedRealtime,
    private val preload: (() -> VideoPreload)? = null
) {
    private var current: Ticket? = null

    internal class Ticket(
        val songKey: String,
        val recordingId: String,
        val created: Long,
        private val options: Deferred<List<VideoVariant>>,
        private val offset: Deferred<Long?>,
        val video: VideoPreload?
    ) {
        // A service-side cancellation (skip or data saver) is not a cancellation of the UI.
        private suspend fun <T> Deferred<T>.result(): T? = try {
            await()
        } catch (_: CancellationException) {
            currentCoroutineContext().ensureActive()
            null
        }

        private var usable = true
        suspend fun variants() = options.result().orEmpty()
        suspend fun correction(clip: ClipSound): Long? =
            if (usable && variants().firstOrNull()?.clip == clip) offset.result().takeIf { usable } else null

        fun cancelMatch() {
            usable = false
            offset.cancel()
        }
        fun cancel() {
            video?.stop()
            cancelMatch()
            options.cancel()
        }
    }

    fun ticket(song: Song, id: String): Ticket? = current?.takeIf {
        it.songKey == song.key && it.recordingId == id && now() - it.created < 15 * 60_000L
    }

    fun releaseVideoMemory() {
        current?.video?.stop()
    }

    fun clear() {
        current?.cancel()
        current = null
    }

    fun start(song: Song, recordingId: String, duration: Long, dataSaver: Boolean) {
        if (song.isLocal || song.podcast || dataSaver) return clear()
        if (ticket(song, recordingId) != null) return
        clear()
        val options = scope.async { loadVideoOptions(song, load) }
        val offset = scope.async {
            val clip = options.await().firstOrNull()?.clip ?: return@async null
            val pair = syncPair(recordingId, clip) ?: return@async null
            if (prefs.contains(pair)) return@async prefs.getLong(pair, 0L)
            val url = clip.url ?: return@async null
            val result = try {
                measure(url, clip.durationDelta(duration))
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                null
            } ?: return@async null
            ensureActive()
            // A manual adjustment made during analysis always wins.
            if (!prefs.contains(pair)) prefs.edit { putLong(pair, result) }
            prefs.getLong(pair, result)
        }
        val ticket = Ticket(song.key, recordingId, now(), options, offset, preload?.invoke())
        current = ticket
        ticket.video?.start(scope, ticket, prefs)
    }
}
