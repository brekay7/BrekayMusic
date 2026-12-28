@file:androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)

package id.brekay.music

import android.media.MediaCodec
import android.media.MediaFormat
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.datasource.DataSource
import androidx.media3.exoplayer.MediaExtractorCompat
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.ForwardingAudioSink
import androidx.media3.extractor.DefaultExtractorsFactory
import kotlinx.coroutines.*
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.abs

internal class SoundTraceSink(sink: AudioSink, private val trace: SoundTrace) : ForwardingAudioSink(sink) {
    private var offsetUs = 0L
    private var lastUs = Long.MIN_VALUE
    private var rate = 0
    private var channels = 0

    override fun configure(format: Format, bufferSize: Int, outputChannels: IntArray?) {
        super.configure(format, bufferSize, outputChannels)
        rate = if (format.pcmEncoding == C.ENCODING_PCM_16BIT) format.sampleRate else 0
        channels = format.channelCount
    }

    override fun setOutputStreamOffsetUs(outputStreamOffsetUs: Long) {
        super.setOutputStreamOffsetUs(outputStreamOffsetUs)
        if (offsetUs != outputStreamOffsetUs) trace.clear()
        offsetUs = outputStreamOffsetUs
    }

    override fun flush() {
        trace.clear()
        lastUs = Long.MIN_VALUE
        super.flush()
    }

    override fun handleBuffer(buffer: ByteBuffer, presentationTimeUs: Long, count: Int): Boolean {
        // Media3 retries the same buffer when the output device is full.
        if (rate > 0 && lastUs != presentationTimeUs && buffer.hasRemaining()) {
            lastUs = presentationTimeUs
            trace.append(buffer, presentationTimeUs - offsetUs, rate, channels)
        }
        return super.handleBuffer(buffer, presentationTimeUs, count)
    }
}

// Inspect only the soundtrack of the selected clip. No AudioTrack, audio focus or output.
// Scan a bounded interval around the current song position, independently of the visible player.
private fun clipTrace(data: DataSource.Factory, uri: String, song: List<SoundBlock>,
    durationDelta: Long): List<SoundBlock>? {
    if (song.isEmpty()) return null
    val extractor = MediaExtractorCompat(DefaultExtractorsFactory(), data)
    try {
        extractor.setDataSource(uri)
        val track = (0 until extractor.trackCount).firstOrNull {
            extractor.getTrackFormat(it).getString(MediaFormat.KEY_MIME)?.startsWith("audio/") == true
        } ?: return null
        val format = extractor.getTrackFormat(track)
        val mime = format.getString(MediaFormat.KEY_MIME) ?: return null
        extractor.selectTrack(track)
        // Duration only bounds the search. It is never used as the answer.
        val startMs = (song.first().ms - 15_000 - (-durationDelta).coerceIn(0, 35_000)).coerceAtLeast(0L)
        val endMs = maxOf(song.last().ms, song.first().ms + 4400) + 22_000 + durationDelta.coerceIn(0, 50_000)
        if (startMs > 0) extractor.seekTo(startMs * 1000, MediaExtractorCompat.SEEK_TO_PREVIOUS_SYNC)
        val decoder = MediaCodec.createDecoderByType(mime)
        try {
            decoder.configure(format, null, null, 0)
            decoder.start()
            val trace = SoundTrace(7000)
            val info = MediaCodec.BufferInfo()
            var rate = format.getInteger(MediaFormat.KEY_SAMPLE_RATE)
            var channels = format.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
            var done = false
            var bytes = 0
            val deadline = System.nanoTime() + 7_000_000_000L
            while (!Thread.currentThread().isInterrupted && System.nanoTime() < deadline) {
                val input = if (done) -1 else decoder.dequeueInputBuffer(2000)
                if (input >= 0) {
                    val time = extractor.sampleTime
                    if (time < 0 || time > endMs * 1000 || bytes >= 1_600_000) {
                        decoder.queueInputBuffer(input, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                        done = true
                    } else {
                        val size = extractor.readSampleData(requireNotNull(decoder.getInputBuffer(input)), 0)
                        if (size < 0) break
                        bytes += size
                        decoder.queueInputBuffer(input, 0, size, time, 0)
                        extractor.advance()
                    }
                }
                val output = decoder.dequeueOutputBuffer(info, if (input >= 0) 0L else 3000L)
                if (output == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                    val fmt = decoder.outputFormat
                    if (fmt.containsKey(MediaFormat.KEY_PCM_ENCODING) &&
                        fmt.getInteger(MediaFormat.KEY_PCM_ENCODING) != C.ENCODING_PCM_16BIT) return null
                    rate = fmt.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                    channels = fmt.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
                } else if (output >= 0) {
                    try {
                        if (info.size > 0) decoder.getOutputBuffer(output)?.let {
                            trace.append(it.order(ByteOrder.LITTLE_ENDIAN), info.presentationTimeUs, rate, channels)
                        }
                    } finally { decoder.releaseOutputBuffer(output, false) }
                    if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) break
                }
            }
            if (Thread.currentThread().isInterrupted) return null
            return trace.snapshot()
        } finally { decoder.release() }
    } finally { extractor.release() }
}

// Wait for enough decoded sound, never for the video player or the UI thread.
internal suspend fun findIntro(uri: String, data: DataSource.Factory, delta: Long,
    current: () -> SoundTrace?): Long? {
    val source = current() ?: return null
    return withTimeoutOrNull(15_000) {
        var samples = source.snapshot()
        // Decode the clip while the service gathers the first seconds of the song.
        while (samples.isEmpty() && source === current()) {
            delay(100)
            samples = source.snapshot()
        }
        if (source !== current()) return@withTimeoutOrNull null
        try {
            val clip = runInterruptible(Dispatchers.IO) { clipTrace(data, uri, samples, delta) }
                ?: return@withTimeoutOrNull null
            samples = source.snapshot()
            while (samples.size < 160 && source === current()) {
                delay(100)
                samples = source.snapshot()
            }
            // At the beginning the song may still contain speech or silence absent in the
            // shorter clip. Reuse the same measurements as more of the song is played.
            repeat(5) { pass ->
                if (source !== current()) return@withTimeoutOrNull null
                val result = withContext(Dispatchers.Default) { matchIntro(samples, clip) }
                if (result != null && abs(result) <= 75_000 && source === current())
                    return@withTimeoutOrNull result
                if (pass < 4) {
                    delay(2000)
                    samples = source.snapshot()
                }
            }
            null
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            // An unavailable soundtrack or decoder must never interrupt ordinary playback.
            null
        }
    }
}
