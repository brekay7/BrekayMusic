@file:androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)

package id.brekay.music

import androidx.compose.runtime.*
import androidx.media3.common.C
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.VideoSize
import androidx.media3.datasource.DataSource
import androidx.media3.exoplayer.ExoPlayer

internal val videoRates = listOf(.5f, .75f, 1f, 1.25f, 1.5f, 1.75f, 2f)

internal class VideoSession(
    val player: ExoPlayer,
    private val data: DataSource.Factory,
    start: Long
) : Player.Listener {
    var choices by mutableStateOf(emptyList<VideoVariant>())
        private set
    var selected by mutableStateOf<VideoVariant?>(null)
        private set
    var position by mutableLongStateOf(start)
        private set
    var duration by mutableLongStateOf(0L)
        private set
    var frame by mutableStateOf(false)
        private set
    var playing by mutableStateOf(false)
        private set
    var buffering by mutableStateOf(true)
        private set
    var error by mutableStateOf(false)
        private set
    var aspect by mutableFloatStateOf(16f / 9f)
        private set
    var speed by mutableFloatStateOf(1f)
        private set
    var requested by mutableStateOf(true)
        private set
    private val failed = mutableSetOf<VideoVariant>()
    private var count = 0
    private var released = false

    init { player.addListener(this) }

    fun load(options: List<VideoVariant>, target: Int) {
        choices = orderedVideo(options, target)
        if (choices.isEmpty()) unavailable() else select(choices.first())
    }

    fun select(variant: VideoVariant) {
        if (released || variant !in choices) return
        if (frame) tick()
        frame = false
        buffering = true
        error = false
        selected = variant
        player.volume = 0f
        player.setMediaSource(variant.mediaSource(data), position)
        player.prepare()
        player.playWhenReady = requested
    }

    fun unavailable() {
        if (released || error) return
        if (frame) tick()
        player.stop()
        val last = selected
        if (last != null) failed += last
        val remaining = choices.filterNot { it in failed }
        val next = remaining.firstOrNull { it.audio == null }
            ?: remaining.firstOrNull { it.height != last?.height } ?: remaining.firstOrNull()
        if (next != null && ++count < 3) select(next)
        else {
            error = true
            playing = false
            frame = false
            buffering = false
        }
    }

    override fun onVideoSizeChanged(videoSize: VideoSize) {
        if (videoSize.width > 0 && videoSize.height > 0)
            aspect = videoSize.width * videoSize.pixelWidthHeightRatio / videoSize.height
    }

    override fun onRenderedFirstFrame() {
        if (released || error || selected == null) return
        frame = true
        count = 0
        player.volume = 1f
    }

    override fun onPlayerError(error: PlaybackException) = unavailable()

    override fun onEvents(player: Player, events: Player.Events) {
        if (released || error || selected == null) return
        if (player.playbackState == Player.STATE_READY &&
            (!player.currentTracks.isTypeSelected(C.TRACK_TYPE_VIDEO) ||
                !player.currentTracks.isTypeSelected(C.TRACK_TYPE_AUDIO))) {
            unavailable()
            return
        }
        if (player.playbackState == Player.STATE_ENDED) requested = false
        if (events.contains(Player.EVENT_PLAY_WHEN_READY_CHANGED) && player.playbackState != Player.STATE_IDLE)
            requested = player.playWhenReady && player.playbackState != Player.STATE_ENDED
        buffering = player.playbackState == Player.STATE_BUFFERING
        playing = player.isPlaying
        if (player.duration > 0) duration = player.duration
        if (frame) tick()
    }

    fun tick() {
        if (!released && frame) position = player.currentPosition.coerceAtLeast(0L)
    }

    fun seek(target: Long) {
        if (duration <= 0 || released) return
        position = target.coerceIn(0L, duration)
        player.seekTo(position)
    }

    fun transport(play: Boolean) {
        requested = play
        if (play && player.playbackState == Player.STATE_ENDED) seek(0)
        player.playWhenReady = play && selected != null && !error
    }

    fun rate(step: Int) {
        val index = (videoRates.indexOf(speed) + step).coerceIn(videoRates.indices)
        speed = videoRates[index]
        player.setPlaybackSpeed(speed)
    }

    fun detach(view: android.view.TextureView) {
        if (!released) player.clearVideoTextureView(view)
    }

    fun release() {
        if (released) return
        tick()
        released = true
        player.removeListener(this)
        player.release()
    }
}
