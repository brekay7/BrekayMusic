@file:androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)

package id.brekay.music

import android.content.SharedPreferences
import android.os.SystemClock
import androidx.core.content.edit
import androidx.compose.runtime.*
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.VideoSize
import androidx.media3.datasource.DataSource
import androidx.media3.exoplayer.ExoPlayer
import kotlin.math.abs

internal val videoRates = listOf(.5f, .75f, 1f, 1.25f, 1.5f, 1.75f, 2f)

internal class VideoSession(
    val player: ExoPlayer,
    private val data: DataSource.Factory,
    start: Long,
    private val audio: Playback? = null,
    private val syncPrefs: SharedPreferences? = null,
    private val recordingId: String? = audio?.song?.key,
    private val preparation: VideoPreparation.Ticket? = null
) : Player.Listener {
    var choices by mutableStateOf(emptyList<VideoVariant>())
        private set
    var selected by mutableStateOf<VideoVariant?>(null)
        private set
    var position by mutableLongStateOf(start)
        private set
    val audioDuration = audio?.duration ?: 0L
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
    private val key = audio?.videoKey
    // Fixed for this decoder's lifetime. A stale callback after skip can never unmute it.
    val followingAudio = audio?.continuingAudio == true
    private var nextCorrection = 0L
    private var syncKey: String? = null
    var offsetMs by mutableLongStateOf(0L)
        private set
    var manual by mutableStateOf(false)
        private set
    var matched by mutableStateOf(false)
        private set
    var matching by mutableStateOf(false)
        private set
    var matchAttempt by mutableIntStateOf(0)
        private set
    val canAlign get() = followingAudio && syncKey != null
    val captionTime get() = if (followingAudio) position + offsetMs else position
    private fun imageTime() = captionTime.coerceAtLeast(0L)

    private fun restoreSync(clip: ClipSound?) {
        val pair = if (followingAudio) syncPair(recordingId, clip) else null
        if (syncKey == pair) return
        syncKey = pair
        matched = pair != null && syncPrefs?.contains(pair) == true
        manual = matched && syncPrefs?.getBoolean("manual/$pair", false) == true
        offsetMs = if (matched) syncPrefs?.getLong(pair, 0L) ?: 0L else 0L
    }

    private fun applyOffset(value: Long, byUser: Boolean) {
        val pair = syncKey ?: return
        if (released || audio?.videoAudio(key) == null) return
        if (byUser) preparation?.cancelMatch()
        manual = byUser
        matched = true
        offsetMs = value.coerceIn(-120_000L, 120_000L)
        syncPrefs?.edit {
            putLong(pair, offsetMs)
            putBoolean("manual/$pair", byUser)
        }
        audioTime()?.let { position = it }
        nextCorrection = SystemClock.elapsedRealtime() + 600
        if (abs(imageTime() - player.currentPosition) > 40) player.seekTo(imageTime())
        followClock()
    }

    fun nudge(deltaMs: Long) = applyOffset(offsetMs + deltaMs, true)

    fun realign() {
        val pair = syncKey ?: return
        preparation?.cancelMatch()
        applyOffset(0, false)
        syncPrefs?.edit {
            remove(pair)
            remove("manual/$pair")
        }
        matched = false
        matchAttempt++
    }

    suspend fun align(clip: ClipSound, trace: () -> SoundTrace?) {
        if (!canAlign || matched || error || released || clip.url == null) return
        val attempt = matchAttempt
        matching = true
        try {
            val prepared = if (attempt == 0) preparation?.correction(clip) else null
            if (manual || released || error || attempt != matchAttempt || selected?.clip != clip) return
            val result = prepared ?: findIntro(clip.url, data, clip.durationDelta(audioDuration), trace) ?: return
            if (!manual && !released && !error && attempt == matchAttempt && selected?.clip == clip)
                applyOffset(result, false)
        } finally { matching = false }
    }

    private fun audioTime() = audio?.videoStart(key)
    val pipReady get() = frame && requested && !error && !released
    val resumeAudio get() = requested && (!error || followingAudio)

    fun returnToAudio(resume: Boolean = resumeAudio) {
        if (released || audio == null || key == null || audio.videoKey != key || audio.song?.key != key) return
        tick()
        if (followingAudio) {
            player.pause()
        } else {
            transport(false)
            if (frame) audio.seek(position)
            // Give up focus before resuming the background player.
            player.stop()
        }
        audio.stopVideo(resume)
    }

    init {
        if (followingAudio) {
            player.setAudioAttributes(AudioAttributes.DEFAULT, false)
            player.setHandleAudioBecomingNoisy(false)
            player.trackSelectionParameters = player.trackSelectionParameters.buildUpon()
                .setTrackTypeDisabled(C.TRACK_TYPE_AUDIO, true).build()
            player.volume = 0f
            speed = audio?.videoAudio(key)?.playbackParameters?.speed ?: 1f
        }
        if (followingAudio) preparation?.video?.attach()
        player.addListener(this)
    }

    fun load(options: List<VideoVariant>, target: Int) {
        choices = orderedVideo(options, target, videoOnly = followingAudio)
        if (choices.isEmpty()) unavailable() else select(choices.first())
    }

    fun select(variant: VideoVariant) {
        if (released || variant !in choices) return
        if (frame) tick()
        frame = false
        buffering = true
        error = false
        selected = variant
        restoreSync(variant.clip)
        nextCorrection = 0L
        audioTime()?.let { position = it }
        player.volume = 0f
        val input = if (followingAudio) preparation?.video?.playback(variant, data) ?: data else data
        player.setMediaSource(variant.mediaSource(input, includeAudio = !followingAudio), imageTime())
        player.prepare()
        if (followingAudio) followClock() else player.playWhenReady = requested
    }

    fun unavailable() {
        if (released || error) return
        if (frame && !followingAudio) tick()
        frame = false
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
        if (followingAudio) followClock() else player.volume = 1f
    }

    // The service owns time, speed, audio focus and all audible output. Move only
    // the image to catch up after a slow network, a remote seek or skipped silence.
    private fun followClock() {
        val source = audio?.videoAudio(key) ?: return
        position = source.currentPosition.coerceAtLeast(0L)
        if (source.duration > 0 && duration != source.duration) duration = source.duration
        requested = source.playWhenReady && source.playbackState != Player.STATE_ENDED && source.playerError == null
        speed = source.playbackParameters.speed
        if (selected == null || error) return
        val run = requested && captionTime >= 0 && source.playbackState == Player.STATE_READY &&
            source.playbackSuppressionReason == Player.PLAYBACK_SUPPRESSION_REASON_NONE
        if (player.playWhenReady != run) player.playWhenReady = run
        if (!frame || player.playbackState != Player.STATE_READY) return
        val drift = imageTime() - player.currentPosition
        val now = SystemClock.elapsedRealtime()
        val correction = when {
            abs(drift) > 550 && now >= nextCorrection -> {
                nextCorrection = now + 2000
                player.seekTo(imageTime())
                1f
            }
            run && abs(drift) > 85 -> if (drift > 0) 1.06f else .94f
            else -> 1f
        }
        val rate = speed * correction
        if (abs(player.playbackParameters.speed - rate) > .001f) player.setPlaybackSpeed(rate)
    }

    override fun onPlayerError(error: PlaybackException) = unavailable()

    override fun onEvents(player: Player, events: Player.Events) {
        if (released || error || selected == null) return
        if (player.playbackState == Player.STATE_READY &&
            (!player.currentTracks.isTypeSelected(C.TRACK_TYPE_VIDEO) ||
                (!followingAudio && !player.currentTracks.isTypeSelected(C.TRACK_TYPE_AUDIO)))) {
            unavailable()
            return
        }
        if (followingAudio && player.playbackState == Player.STATE_ENDED) {
            if (frame) returnToAudio() else unavailable()
            return
        }
        if (player.playbackState == Player.STATE_ENDED) requested = false
        if (!followingAudio && events.contains(Player.EVENT_PLAY_WHEN_READY_CHANGED) &&
            player.playbackState != Player.STATE_IDLE && player.playbackState != Player.STATE_ENDED)
            requested = player.playWhenReady
        buffering = player.playbackState == Player.STATE_BUFFERING
        playing = player.isPlaying
        if (player.duration > 0) duration = if (followingAudio && audioDuration > 0) audioDuration else player.duration
        if (followingAudio && player.playbackState == Player.STATE_READY && frame) followClock()
        if (frame && !followingAudio) tick()
    }

    fun tick() {
        if (released) return
        if (followingAudio) followClock()
        else if (frame) position = player.currentPosition.coerceAtLeast(0L)
    }

    fun seek(target: Long) {
        if (duration <= 0 || released) return
        position = target.coerceIn(0L, duration)
        if (followingAudio) {
            if (audio?.videoAudio(key) == null) return
            audio.seek(position)
            nextCorrection = SystemClock.elapsedRealtime() + 1000
        }
        player.seekTo(imageTime())
    }

    fun transport(play: Boolean) {
        if (released) return
        requested = play
        if (followingAudio) {
            val source = audio?.videoAudio(key) ?: return
            if (play && source.playbackState == Player.STATE_ENDED) source.seekTo(0L)
            if (source.playWhenReady != play) source.playWhenReady = play
            followClock()
            return
        }
        if (play && player.playbackState == Player.STATE_ENDED) seek(0)
        player.playWhenReady = play && selected != null && !error
    }

    fun rate(step: Int) {
        val index = (videoRates.indexOf(speed) + step).coerceIn(videoRates.indices)
        speed = videoRates[index]
        if (followingAudio) audio?.videoAudio(key)?.setPlaybackSpeed(speed)
        player.setPlaybackSpeed(speed)
    }

    fun detach(view: android.view.TextureView) {
        if (!released) player.clearVideoTextureView(view)
    }

    fun release() {
        if (released) return
        tick()
        released = true
        if (followingAudio) preparation?.video?.detach()
        player.removeListener(this)
        player.release()
    }
}
