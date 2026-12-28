@file:androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)

package id.brekay.music

import android.net.Uri
import android.os.SystemClock
import android.util.LruCache
import androidx.core.net.toUri
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import org.schabi.newpipe.extractor.services.youtube.YoutubeParsingHelper
import java.io.IOException
import java.io.InterruptedIOException
import kotlin.math.abs

data class AudioVariant(val url: String, val kbps: Int, val format: Int)

internal fun orderedAudio(options: List<AudioVariant>, quality: AudioQuality): List<AudioVariant> {
    val target = quality.kbps
    return options.filter {
        val uri = it.url.toUri()
        uri.scheme == "https" && uri.host?.endsWith(".googlevideo.com") == true
    }.distinctBy { it.url }.sortedBy {
        when {
            it.kbps <= 0 -> Int.MAX_VALUE
            target == null -> -it.kbps
            else -> abs(it.kbps - target)
        }
    }
}

internal data class AudioChoices(val id: String, val variants: List<AudioVariant>, val created: Long)

internal class StreamResolver(private val source: MusicSource, val library: Library) {
    private val cache = LruCache<Pair<String, AudioQuality>, AudioChoices>(32)
    fun activeId(song: Song): String = cache.get(song.key to library.quality)?.id ?: song.key

    fun invalidate() = cache.evictAll()
    fun invalidate(song: Song) {
        forgetMatch(song)
        AudioQuality.entries.forEach { cache.remove(song.key to it) }
    }

    fun song(spec: DataSpec): Song {
        if (spec.uri.scheme != "brekay" || spec.uri.host != "song") throw IOException("Invalid media URI")
        return try { Song.decode(requireNotNull(spec.uri.getQueryParameter("data"))) }
        catch (e: Exception) { throw IOException("Invalid metadata", e) }
    }

    private fun load(track: Song, quality: AudioQuality): AudioChoices {
        val variants = orderedAudio(source.audioStreams(track), quality)
        if (variants.isEmpty()) throw NoRecording()
        return AudioChoices(track.videoId, variants, SystemClock.elapsedRealtime())
    }

    fun choices(song: Song, quality: AudioQuality, force: Boolean = false): AudioChoices {
        val key = song.key to quality
        val current = cache.get(key)
        if (!force && current != null && SystemClock.elapsedRealtime() - current.created < 15 * 60_000L) return current
        var id = song.videoId
        val choices = try {
            val resolved = resolve(song, source)
            id = resolved.videoId
            load(resolved, quality)
        } catch (e: Exception) {
            if (e is InterruptedIOException || Thread.currentThread().isInterrupted) throw IOException(e)
            alternate(song, quality, id) ?: run {
                if (e is NoRecording) library.available.missing(song)
                throw IOException("No matching playable recording", e)
            }
        }
        cache.put(key, choices)
        return choices
    }

    fun alternate(song: Song, quality: AudioQuality, failed: String): AudioChoices? {
        // Only consider another upload of the same track, never a loosely matching search hit.
        val clean = cleanTrack(song.title, song.artist)
        if (clean.artist.isBlank() || clean.title.isBlank()) return null
        try {
            val found = source.search("${clean.artist.primary()} ${clean.title}")
            val candidates = YoutubeMusicSource.matchingSongs(song, found)
                .filter { it.videoId.isNotBlank() && it.videoId != failed && it.videoId != song.videoId }
                .distinctBy { it.videoId }.take(2)
            for (track in candidates) {
                try {
                    val result = load(track, quality)
                    rememberMatch(song, track)
                    return result
                } catch (e: Exception) {
                    if (e is InterruptedIOException || Thread.currentThread().isInterrupted) throw e
                }
            }
            return null
        } catch (e: Exception) {
            if (e is InterruptedIOException || Thread.currentThread().isInterrupted) throw IOException(e)
            return null
        }
    }

    fun prefer(song: Song, quality: AudioQuality, choices: AudioChoices, variant: AudioVariant) {
        val picked = choices.copy(variants = listOf(variant) + choices.variants.filterNot { it == variant })
        cache.put(song.key to quality, picked)
    }

    fun request(dataSpec: DataSpec, variant: AudioVariant): DataSpec {
        val request = dataSpec.buildUpon().setUri(variant.url.toUri())
        if (YoutubeParsingHelper.isVisionOsStreamingUrl(variant.url)) {
            request.setHttpMethod(DataSpec.HTTP_METHOD_POST).setHttpBody(byteArrayOf(0x78, 0))
                .setHttpRequestHeaders(mapOf("User-Agent" to YoutubeParsingHelper.getVisionOsUserAgent(localeID)))
        }
        return request.build()
    }

    fun resolveDataSpec(spec: DataSpec) = request(spec, choices(song(spec), library.quality).variants.first())
}

// Each Media3 source pins its recording and codec, so a seek cannot mix offsets from different files.
internal class MusicDataSource(private val delegate: DataSource, private val resolver: StreamResolver,
    private val allowOffline: Boolean) : DataSource by delegate {
    private data class Selection(val key: String, val quality: AudioQuality, val id: String, val format: Int)
    private var selection: Selection? = null

    override fun open(dataSpec: DataSpec): Long {
        if (dataSpec.uri.scheme != "brekay") return delegate.open(dataSpec)
        val song = resolver.song(dataSpec)
        val pinned = selection?.takeIf { it.key == song.key && dataSpec.position > 0 }
        if (allowOffline && pinned == null) {
            resolver.library.offline(song)?.takeIf { it.length() > 0L }?.let { file ->
                try { return delegate.open(dataSpec.withUri(Uri.fromFile(file))) }
                catch (_: IOException) { runCatching { delegate.close() } }
            }
        }
        val quality = pinned?.quality ?: resolver.library.quality
        var error: IOException? = null
        fun tryOpen(options: AudioChoices): Long? {
            if (pinned != null && pinned.id != options.id) return null
            for (variant in options.variants.filter { pinned == null || it.format == pinned.format }.take(3)) {
                if (Thread.currentThread().isInterrupted) throw InterruptedIOException()
                try {
                    val size = delegate.open(resolver.request(dataSpec, variant))
                    if (size == 0L && dataSpec.position == 0L) throw IOException("Empty response")
                    selection = Selection(song.key, quality, options.id, variant.format)
                    resolver.prefer(song, quality, options, variant)
                    return size
                } catch (e: IOException) {
                    runCatching { delegate.close() }
                    if (e is InterruptedIOException || Thread.currentThread().isInterrupted) throw e
                    error = e
                }
            }
            return null
        }
        val original = resolver.choices(song, quality)
        tryOpen(original)?.let { return it }
        resolver.invalidate(song)
        if (pinned != null) {
            tryOpen(resolver.choices(song, quality, force = true))?.let { return it }
        } else if (dataSpec.position == 0L) {
            resolver.alternate(song, quality, original.id)?.let { tryOpen(it) }?.let { return it }
        }
        throw error ?: IOException("Stream no longer available")
    }
}
