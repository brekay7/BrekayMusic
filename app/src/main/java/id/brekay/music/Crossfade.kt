@file:androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)

package id.brekay.music

import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.ShuffleOrder
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

internal fun overlapMs(fade: Int, duration: Long) =
    if (duration <= 0) 0L else minOf(fade.toLong(), duration / 3)

internal fun overlapGains(elapsed: Long, length: Long): Pair<Float, Float> {
    if (length <= 0 || elapsed >= length) return 0f to 1f
    val angle = elapsed.coerceAtLeast(0) * PI / (2 * length)
    return cos(angle).toFloat() to sin(angle).toFloat()
}

internal fun ExoPlayer.followQueue(source: ExoPlayer, index: Int) {
    setMediaItems(List(source.mediaItemCount) { source.getMediaItemAt(it) }, index, 0)
    repeatMode = source.repeatMode
    if (source.shuffleModeEnabled) {
        val timeline = source.currentTimeline
        var current = timeline.getFirstWindowIndex(true)
        val order = IntArray(timeline.windowCount) {
            val value = current
            current = timeline.getNextWindowIndex(current, Player.REPEAT_MODE_OFF, true)
            value
        }
        setShuffleOrder(ShuffleOrder.DefaultShuffleOrder(order, System.nanoTime()))
        shuffleModeEnabled = true
    }
}

// Both decoders exist only near a transition. Only the foreground player owns
// audio focus, the MediaSession, history, errors and transport commands.
internal class Crossfade(private val library: Library, private val create: () -> ExoPlayer,
    private val promote: (ExoPlayer) -> Unit) {
    private var standby: ExoPlayer? = null
    private var outgoing: ExoPlayer? = null
    private var window = 0L
    private var attempted = false
    private var continuousStart = false

    fun reset(continuous: Boolean = false) {
        continuousStart = continuous
        attempted = false
        standby?.release()
        standby = null
        outgoing?.release()
        outgoing = null
    }

    private fun ExoPlayer.gain(level: Float) {
        if (volume != level) volume = level
    }

    private fun switch(old: ExoPlayer, next: ExoPlayer, remaining: Long) {
        standby = null
        outgoing = old
        window = remaining
        old.pauseAtEndOfMediaItems = true
        old.setAudioAttributes(AudioAttributes.DEFAULT, false)
        next.setAudioAttributes(AudioAttributes.DEFAULT, true)
        next.playbackParameters = old.playbackParameters
        next.play()
        promote(next)
        continuousStart = true
        attempted = false
    }

    // Call on the application looper. Return the time until the next envelope update.
    fun step(player: ExoPlayer): Long {
        val fade = library.fadeMs
        val pos = player.currentPosition
        val duration = player.duration
        val left = if (duration > 0) duration - pos else Long.MAX_VALUE
        val ramp = overlapMs(fade, duration)
        val next = if (player.repeatMode == Player.REPEAT_MODE_ONE) player.currentMediaItemIndex
            else player.nextMediaItemIndex
        val follows = library.gapless && next != C.INDEX_UNSET && player.mediaItemCount > 0
        val old = outgoing
        if (old != null) {
            if (!player.isPlaying) {
                old.pause()
                return 500
            }
            val elapsed = maxOf(pos, window - (old.duration - old.currentPosition))
            if (elapsed < window && old.playbackState == Player.STATE_READY && old.playerError == null) {
                val (a, b) = overlapGains(elapsed, window)
                old.gain(a)
                player.gain(b)
                if (!old.playWhenReady) old.play()
                return 24
            }
            old.release()
            outgoing = null
            player.gain(1f)
        }
        if (follows && !library.dataSaver && ramp > 0 && left in 1..(ramp + 8000) && player.isPlaying) {
            if (!attempted) {
                attempted = true
                try {
                    standby = create()
                    standby?.apply {
                        volume = 0f
                        skipSilenceEnabled = library.skipSilence
                        followQueue(player, next)
                        prepare()
                    }
                } catch (_: RuntimeException) {
                    standby?.release()
                    standby = null
                }
            }
            val ready = standby
            if (ready != null && ready.currentMediaItemIndex == next &&
                ready.playbackState == Player.STATE_READY && left in 100..ramp &&
                (ready.duration <= 0 || left <= ready.duration / 3)) {
                switch(player, ready, left)
                return 20
            }
        }
        // If the next track isn't buffered, let Media3 join the playlist at
        // normal gain instead of fading into silence and waiting for a decoder.
        val gain = when {
            fade == 0 -> 1f
            !continuousStart && pos < fade -> fadeGain(pos, duration, fade)
            !follows && left <= ramp -> fadeGain(pos, duration, fade)
            else -> 1f
        }
        player.gain(gain)
        return when {
            !player.isPlaying || fade == 0 -> 1000
            (!continuousStart && pos < fade) || left <= ramp + 120 -> 24
            left <= ramp + 1200 -> 100
            else -> (left - ramp - 8500).coerceIn(500, 3000)
        }
    }
}
