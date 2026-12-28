@file:androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)

package id.brekay.music

import android.app.ActivityManager
import android.app.Application
import android.net.ConnectivityManager
import android.os.PowerManager
import android.app.PendingIntent
import android.content.Intent
import android.content.Context
import androidx.media3.common.audio.SonicAudioProcessor
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.DefaultAudioSink
import androidx.media3.exoplayer.audio.SilenceSkippingAudioProcessor
import android.net.Uri
import androidx.core.net.toUri
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import androidx.media3.datasource.DefaultDataSource
import androidx.compose.runtime.snapshotFlow
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.isActive
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService

class BrekayApp : Application() {
    override fun onCreate() {
        super.onCreate()
        // Remove the obsolete local account preference when upgrading from 0.4.
        deleteSharedPreferences("google")
    }

    @Volatile internal var soundTrace: SoundTrace? = null
    internal val videoSync by lazy { getSharedPreferences("video_sync", MODE_PRIVATE) }
    internal var videoPreparation: VideoPreparation? = null
    internal var visible = false

    @Suppress("DEPRECATION")
    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        if (level == android.content.ComponentCallbacks2.TRIM_MEMORY_RUNNING_CRITICAL ||
            level >= android.content.ComponentCallbacks2.TRIM_MEMORY_BACKGROUND)
            videoPreparation?.releaseVideoMemory()
    }
    val library by lazy { Library(this) }
    val source by lazy { YoutubeMusicSource() }
    internal val resolver by lazy { StreamResolver(source, library) }
    internal val transfers by lazy { Transfers(library, resolver) }
}

fun Song.mediaItem(): MediaItem {
    val data = encode()
    val metadata = MediaMetadata.Builder().setTitle(title).setArtist(artist)
    if (artwork.startsWith("https://")) metadata.setArtworkUri(artwork.toUri())
    val uri = if (isLocal) localUri.toUri().also { require(it.scheme == "content") }
        else Uri.Builder().scheme("brekay").authority("song").appendQueryParameter("data", data).build()
    return MediaItem.Builder().setMediaId(data).setUri(uri)
        .setMediaMetadata(metadata.build()).build()
}

// Keep quiet music and short breaks intact. Media3 tracks skipped frames in the media clock.
internal fun musicSilenceProcessor() = SilenceSkippingAudioProcessor(
    // Media3 1.6.1 sizes its PCM silence buffer in bytes from a frame count.
    // This preserves at least 400 ms in stereo and 800 ms in mono.
    1_600_000L, 0.02f, 850_000L, 100, 96
)

internal class MusicRenderers(context: Context, private val library: Library,
    val trace: SoundTrace = SoundTrace()) : DefaultRenderersFactory(context) {
    override fun buildAudioSink(context: Context, enableFloatOutput: Boolean,
        enableAudioTrackPlaybackParams: Boolean): AudioSink {
        val chain = DefaultAudioSink.DefaultAudioProcessorChain(
            arrayOf(MusicEqualizer { library.eq }), musicSilenceProcessor(), SonicAudioProcessor())
        val sink = DefaultAudioSink.Builder(context).setAudioProcessorChain(chain)
            .setEnableFloatOutput(false).setEnableAudioTrackPlaybackParams(enableAudioTrackPlaybackParams)
            .build()
        return SoundTraceSink(sink, trace)
    }
}

internal fun applyGapless(player: ExoPlayer, enabled: Boolean) {
    // Retain the same audio sink across media item boundaries. Skip silence is independent of preload.
    player.pauseAtEndOfMediaItems = false
    player.preloadConfiguration = if (enabled) ExoPlayer.PreloadConfiguration(8_000_000L)
        else ExoPlayer.PreloadConfiguration.DEFAULT
}

class MusicService : MediaSessionService() {
    private val scope = MainScope()
    private lateinit var mixer: Crossfade
    private lateinit var session: MediaSession

    override fun onCreate() {
        super.onCreate()
        val app = application as BrekayApp
        val resolver = app.resolver
        val http = OkHttpDataSource.Factory(client.newBuilder()
            .callTimeout(0, java.util.concurrent.TimeUnit.SECONDS).build())
        val upstream = DefaultDataSource.Factory(this, http)
        val sourceFactory = DefaultMediaSourceFactory(this).setDataSourceFactory {
            MusicDataSource(upstream.createDataSource(), resolver, allowOffline = true)
        }
        // Never mix the preloaded or fading player's timestamps into the active track.
        val traces = java.util.WeakHashMap<ExoPlayer, SoundTrace>()
        fun build(focus: Boolean): ExoPlayer {
            val renderers = MusicRenderers(this, app.library)
            return ExoPlayer.Builder(this, renderers)
                .setLoadControl(androidx.media3.exoplayer.DefaultLoadControl.Builder()
                    .setBufferDurationsMs(12000,25000,900,2200).build())
                .setMediaSourceFactory(sourceFactory)
                .setAudioAttributes(AudioAttributes.DEFAULT, focus)
                .setHandleAudioBecomingNoisy(true)
                .setUsePlatformDiagnostics(false)
                .setWakeMode(C.WAKE_MODE_NETWORK)
                .build().also { traces[it] = renderers.trace }
        }

        val library = app.library
        var active = build(true)
        app.soundTrace = traces[active]
        val lowRam = getSystemService(ActivityManager::class.java)?.isLowRamDevice == true
        val network = getSystemService(ConnectivityManager::class.java)
        val power = getSystemService(PowerManager::class.java)
        val preparation = VideoPreparation(scope, app.videoSync, app.source::clips,
            measure = { url, delta -> findIntro(url, app.videoData(), delta) { app.soundTrace } },
            preload = {
                VideoPreload(app.videoData(), lowRam,
                    metered = { network?.isActiveNetworkMetered != false },
                    visible = { app.visible },
                    songPosition = {
                        if (power?.isInteractive == false || library.dataSaver) null else preloadPosition(active)
                    })
            })
        app.videoPreparation = preparation
        val openApp = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        session = MediaSession.Builder(this, active).setSessionActivity(openApp).build()
        val wake = kotlinx.coroutines.channels.Channel<Unit>(kotlinx.coroutines.channels.Channel.CONFLATED)
        var counted = false
        var retried: String? = null
        fun onPlaybackStarted() {
            if (!active.isPlaying) return
            val id = active.currentMediaItem?.mediaId ?: return
            val song = runCatching { Song.decode(id) }.getOrNull() ?: return
            if (!counted) {
                counted = true
                library.played(song)
            }
            val duration = active.duration.takeIf { it > 0L } ?: song.seconds * 1000
            preparation.start(song, resolver.activeId(song), duration, library.dataSaver)
        }
        val listener = object : Player.Listener {
            override fun onTimelineChanged(timeline: androidx.media3.common.Timeline, reason: Int) {
                if (reason == Player.TIMELINE_CHANGE_REASON_PLAYLIST_CHANGED) mixer.reset()
            }

            override fun onPositionDiscontinuity(oldPosition: Player.PositionInfo, newPosition: Player.PositionInfo,
                reason: Int) {
                mixer.reset(continuous = reason == Player.DISCONTINUITY_REASON_AUTO_TRANSITION && library.gapless)
            }

            override fun onEvents(player: Player, events: Player.Events) {
                if (player !== active || events.size() == 1 && events.contains(Player.EVENT_VOLUME_CHANGED)) return
                if (events.containsAny(Player.EVENT_REPEAT_MODE_CHANGED, Player.EVENT_SHUFFLE_MODE_ENABLED_CHANGED)) {
                    mixer.reset()
                }
                if (events.contains(Player.EVENT_MEDIA_ITEM_TRANSITION) || player.playerError != null ||
                    player.playbackState == Player.STATE_IDLE || player.playbackState == Player.STATE_ENDED) {
                    preparation.clear()
                }
                if (events.contains(Player.EVENT_MEDIA_ITEM_TRANSITION)) {
                    retried = null
                    counted = false
                }
                if (events.contains(Player.EVENT_PLAYER_ERROR) && player.playerError != null) {
                    mixer.reset()
                    val id = player.currentMediaItem?.mediaId
                    if (id != null) {
                        val failed = runCatching { Song.decode(id) }.getOrNull()
                        if (failed != null) resolver.invalidate(failed)
                        // Only skip confirmed missing recordings. Leave a network outage
                        // on the current item for retry and never loop over a broken queue.
                        if (failed != null && !library.available.allowed(failed) && player.playWhenReady &&
                            player.currentMediaItemIndex + 1 < player.mediaItemCount) {
                            player.seekToDefaultPosition(player.currentMediaItemIndex + 1)
                            player.prepare()
                        } else if (retried != id && player.playWhenReady) {
                            retried = id
                            player.prepare()
                        }
                    }
                }
                if (!counted || events.contains(Player.EVENT_IS_PLAYING_CHANGED)) onPlaybackStarted()
                wake.trySend(Unit)
            }
        }
        fun configure() {
            // Crossfade has its own short preparation window. No extra Media3 preload in that mode.
            applyGapless(active, library.gapless && (library.fadeMs == 0 || library.dataSaver))
            active.skipSilenceEnabled = library.skipSilence
        }
        mixer = Crossfade(library, { build(false) }) { incoming ->
            active.removeListener(listener)
            preparation.clear()
            active = incoming
            app.soundTrace = traces[incoming]
            retried = null
            counted = false
            configure()
            active.addListener(listener)
            session.player = active
            onPlaybackStarted()
        }
        active.addListener(listener)
        scope.launch {
            snapshotFlow { listOf(library.gapless, library.fadeMs, library.skipSilence, library.dataSaver, library.quality) }
                .collect {
                    mixer.reset()
                    configure()
                    if (library.dataSaver) preparation.clear() else onPlaybackStarted()
                    wake.trySend(Unit)
                }
        }
        scope.launch {
            while (isActive) {
                val wait = mixer.step(active)
                if (active.isPlaying && library.fadeMs > 0) {
                    kotlinx.coroutines.withTimeoutOrNull(wait) { wake.receive() }
                } else wake.receive()
            }
        }
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo) = session

    override fun onTaskRemoved(rootIntent: Intent?) {
        // Keep an active or buffering session when the user swipes away the task.
        if (!keepAudioRunning(session.player)) super.onTaskRemoved(rootIntent)
    }

    override fun onDestroy() {
        val app = application as BrekayApp
        app.videoPreparation?.clear()
        app.videoPreparation = null
        app.soundTrace = null
        scope.cancel()
        mixer.reset()
        session.player.release()
        session.release()
        super.onDestroy()
    }
}

internal fun keepAudioRunning(player: Player) = player.playWhenReady && player.playerError == null &&
    (player.playbackState == Player.STATE_BUFFERING || player.playbackState == Player.STATE_READY)
