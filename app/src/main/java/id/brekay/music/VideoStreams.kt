@file:androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)

package id.brekay.music

import android.content.Context
import androidx.media3.common.AudioAttributes
import androidx.media3.common.MediaItem
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.ResolvingDataSource
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.MediaSource
import androidx.media3.exoplayer.source.MergingMediaSource
import androidx.media3.exoplayer.source.ProgressiveMediaSource
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import org.schabi.newpipe.extractor.ServiceList.YouTube
import org.schabi.newpipe.extractor.stream.AudioTrackType
import org.schabi.newpipe.extractor.stream.DeliveryMethod
import org.schabi.newpipe.extractor.stream.Stream
import java.util.concurrent.TimeUnit
import kotlin.math.abs

internal data class VideoVariant(val height: Int, val video: String, val audio: String? = null)

private val videoIdPattern = Regex("[A-Za-z0-9_-]{11}")

internal fun streamUrl(url: String): Boolean {
    val parsed = url.toHttpUrlOrNull() ?: return false
    return parsed.isHttps && parsed.host.endsWith(".googlevideo.com")
}

private fun Stream.progressive() = isUrl && deliveryMethod == DeliveryMethod.PROGRESSIVE_HTTP && streamUrl(content)

// Prefer a single progressive file at equal quality. Separate tracks must come from the same upload.
internal fun videoVariants(id: String): List<VideoVariant> {
    require(videoIdPattern.matches(id))
    val extractor = YouTube.getStreamExtractor("https://www.youtube.com/watch?v=$id")
    extractor.fetchPage()
    val sounds = extractor.audioStreams.filter { it.progressive() }
    val original = sounds.filter { it.audioTrackType == AudioTrackType.ORIGINAL || it.audioTrackType == null }
        .ifEmpty { sounds }
    val sound = original.firstOrNull { it.itag == 140 } ?: original.firstOrNull()
    return (extractor.videoStreams + extractor.videoOnlyStreams).asSequence()
        .filter { it.progressive() && (!it.isVideoOnly() || sound != null) }
        .sortedBy { if (!it.isVideoOnly()) 0 else if (it.codec.orEmpty().startsWith("avc")) 1 else 2 }
        .map { stream ->
            val height = stream.height.takeIf { it > 0 } ?: stream.getResolution().takeWhile(Char::isDigit).toIntOrNull() ?: 0
            VideoVariant(height, stream.content, if (stream.isVideoOnly()) sound?.content else null)
        }.filter { it.height in 144..1080 }.distinctBy { it.video }.toList()
}

internal fun YoutubeMusicSource.clips(song: Song): List<VideoVariant> {
    if (song.isLocal || song.videoId.isNotEmpty() && !videoIdPattern.matches(song.videoId)) return emptyList()
    val official = if (song.podcast) null else runCatching { musicVideo(song) }.getOrNull()
    val original = song.videoId.takeIf { it.isNotBlank() }
    val ids = listOfNotNull(official, original).distinct()
    for (id in ids) {
        if (Thread.currentThread().isInterrupted) return emptyList()
        val choices = runCatching { videoVariants(id) }.getOrNull()
        if (!choices.isNullOrEmpty()) return choices
    }
    if (original != null || song.podcast) return emptyList()
    val matched = resolve(song, this).videoId
    return if (matched in ids) emptyList() else videoVariants(matched)
}

internal fun orderedVideo(options: List<VideoVariant>, target: Int): List<VideoVariant> =
    options.sortedWith(compareBy<VideoVariant> { abs(it.height - target) }.thenBy { it.height })

private val videoClient by lazy {
    client.newBuilder().callTimeout(0, TimeUnit.SECONDS).readTimeout(12, TimeUnit.SECONDS).build()
}

internal fun BrekayApp.videoData(): DataSource.Factory =
    ResolvingDataSource.Factory(OkHttpDataSource.Factory(videoClient)) { spec ->
        resolver.request(spec, AudioVariant(spec.uri.toString(), 0, 0))
    }

internal fun VideoVariant.mediaSource(data: DataSource.Factory): MediaSource {
    val factory = ProgressiveMediaSource.Factory(data)
    fun track(url: String) = factory.createMediaSource(MediaItem.fromUri(url))
    return if (audio == null) track(video) else MergingMediaSource(true, true, track(video), track(audio))
}

internal fun videoDecoder(context: Context): ExoPlayer =
    ExoPlayer.Builder(context, DefaultRenderersFactory(context).setEnableDecoderFallback(true))
        .setAudioAttributes(AudioAttributes.DEFAULT, true)
        .setHandleAudioBecomingNoisy(true)
        .setUsePlatformDiagnostics(false)
        .setLoadControl(DefaultLoadControl.Builder().setBufferDurationsMs(4500, 14000, 750, 1500).build())
        .build()
