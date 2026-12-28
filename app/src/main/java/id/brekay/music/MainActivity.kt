package id.brekay.music

import android.app.Application
import android.content.ComponentName
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.ContextCompat
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken

class MainActivity : ComponentActivity() {
    private val television = BuildConfig.TV
    internal val pip by lazy { VideoPip(this) }

    override fun onUserLeaveHint() {
        super.onUserLeaveHint()
        pip.onHome()
    }

    private val updates: Updates by viewModels()

    override fun onStart() {
        super.onStart()
        (application as BrekayApp).visible = true
        updates.checkNow()
    }

    override fun onStop() {
        (application as BrekayApp).visible = false
        super.onStop()
    }

    private val model: MusicModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(SystemBarStyle.dark(0), SystemBarStyle.dark(0))
        setContent {
            androidx.compose.runtime.CompositionLocalProvider(LocalUpdates provides updates, LocalPip provides pip.showing) {
                BrekayScreen(model.library, model.playback, model.search, television)
                if (!pip.showing) {
                    ActivityStats(model.library.statistics)
                    UpdatePrompt(updates)
                }
            }
        }
    }
}

class MusicModel(app: Application) : AndroidViewModel(app) {
    val library = (app as BrekayApp).library
    val search = SongSearch((app as BrekayApp).source)
    val playback = Playback(search.source, library, viewModelScope)
    private val controller = MediaController.Builder(app,
        SessionToken(app, ComponentName(app, MusicService::class.java))).buildAsync()

    init {
        controller.addListener({
            if (!controller.isCancelled) {
                runCatching { playback.bind(controller.get()) }
                    .onFailure { playback.failedToConnect = true }
            }
        }, ContextCompat.getMainExecutor(app))
    }

    override fun onCleared() {
        playback.unbind()
        MediaController.releaseFuture(controller)
    }
}

class Playback(private val source: MusicSource? = null, private val library: Library? = null,
    private val scope: CoroutineScope? = null) : Player.Listener {
    internal var onPlayRequested: (() -> Unit)? = null
    private var radio: Job? = null
    private var pendingRadio: Song? = null
    var radioTitle by mutableStateOf<String?>(null)
        private set

    private var engine: Player? = null
    var failedToConnect by mutableStateOf(false)
    var queue by mutableStateOf(emptyList<Song>())
        private set
    var index by mutableStateOf(0)
        private set
    var playing by mutableStateOf(false)
        private set
    var loading by mutableStateOf(false)
        private set
    var error by mutableStateOf(false)
        private set
    var shuffled by mutableStateOf(false)
        private set
    var repeat by mutableStateOf(Player.REPEAT_MODE_OFF)
        private set
    var duration by mutableStateOf(0L)
        private set
    var position by mutableStateOf(0L)
        private set
    val song get() = queue.getOrNull(index)
    private data class Request(val tracks: List<Song>, val index: Int, val watch: Boolean)
    private var pending: Request? = null
    var videoKey by mutableStateOf<String?>(null)
        private set

    // When opening a clip from an active song, the service remains the only audio player.
    private var originalSpeed = 1f
    internal var continuingAudio by mutableStateOf(false)
        private set

    fun watch(songs: List<Song>, start: Int = 0) = select(songs, start, true)

    fun showVideo() {
        val track = song ?: return
        if (track.isLocal || videoKey == track.key) return
        val player = engine ?: return
        tick()
        continuingAudio = player.playWhenReady && player.playbackState != Player.STATE_ENDED && player.playerError == null
        originalSpeed = player.playbackParameters.speed
        videoKey = track.key
    }

    internal fun videoStart(key: String?): Long? {
        return videoAudio(key)?.currentPosition?.coerceAtLeast(0L)
    }

    internal fun videoAudio(key: String?): Player? {
        if (key == null || !continuingAudio || key != videoKey || key != song?.key) return null
        return engine?.takeIf { it.currentMediaItemIndex == index }
    }

    private fun clearVideo() {
        val restore = continuingAudio
        continuingAudio = false
        videoKey = null
        if (restore) engine?.let { player ->
            if (player.playbackParameters.speed != originalSpeed) player.setPlaybackSpeed(originalSpeed)
        }
    }

    fun stopVideo(resume: Boolean = false) {
        if (videoKey == null) return
        val shared = continuingAudio
        clearVideo()
        val player = engine ?: return
        if (shared) {
            // Returning to the cover must not seek, restart or rebuffer the same audio.
            if (!resume && player.playWhenReady) player.pause()
        } else if (resume) {
            if (player.playbackState == Player.STATE_IDLE) player.prepare()
            if (!player.playWhenReady) player.play()
        }
    }

    fun bind(player: Player) {
        engine = player
        player.addListener(this)
        sync(player)
        pending?.let { select(it.tracks, it.index, it.watch) }
        pending = null
        pendingRadio?.let { playRadio(it) }
        pendingRadio = null
    }

    fun unbind() {
        radio?.cancel()
        engine?.removeListener(this)
        engine = null
    }

    override fun onEvents(player: Player, events: Player.Events) {
        if (events.size() == 1 && events.contains(Player.EVENT_VOLUME_CHANGED)) return
        sync(player, events.contains(Player.EVENT_TIMELINE_CHANGED))
    }

    private var ids = emptyList<String>()
    private fun sync(player: Player, timelineChanged: Boolean = true) {
        if (timelineChanged || player.mediaItemCount != ids.size) {
            val next = List(player.mediaItemCount) { player.getMediaItemAt(it).mediaId }
            if (ids != next) {
                val known = ids.zip(queue).toMap()
                queue = next.map { known[it] ?: Song.decode(it) }
                ids = next
            }
        }
        index = player.currentMediaItemIndex
        error = player.playerError != null
        loading = player.playbackState == Player.STATE_BUFFERING && player.playWhenReady
        playing = player.playWhenReady && !error && player.playbackState != Player.STATE_ENDED
        duration = player.duration.takeIf { it > 0 } ?: ((song?.seconds ?: 0) * 1000)
        shuffled = player.shuffleModeEnabled
        repeat = player.repeatMode
        // Keep the video open on remote pause, but release it when its source is gone.
        val finished = continuingAudio && (error || player.playbackState == Player.STATE_ENDED)
        if (videoKey != null && (song?.key != videoKey || playing && !continuingAudio || finished)) clearVideo()
        tick()
    }

    fun tick() { position = engine?.currentPosition?.coerceAtLeast(0) ?: 0 }

    fun play(songs: List<Song>, start: Int = 0) = select(songs, start, false)

    private fun select(songs: List<Song>, start: Int, watch: Boolean) {
        if (start !in songs.indices) return
        if (!watch && library != null && songs.any { !library.available.allowed(it) && it.key !in library.downloadsByKey }) {
            val filtered = songs.filter { library.available.allowed(it) || it.key in library.downloadsByKey }
            if (filtered.isEmpty()) return
            val next = songs.take(start).count { library.available.allowed(it) || it.key in library.downloadsByKey }
            select(filtered, next % filtered.size, false)
            return
        }
        radio?.cancel()
        pendingRadio = null
        radioTitle = null
        val player = engine
        if (player == null) {
            pending = Request(songs, start, watch)
            return
        }
        val video = watch && !songs[start].isLocal
        if (video && song?.key == songs[start].key && playing) {
            showVideo()
            onPlayRequested?.invoke()
            return
        }
        clearVideo()
        if (video) {
            player.pause()
            player.stop()
        }
        player.setMediaItems(songs.map(Song::mediaItem), start, 0)
        // A stopped session can defer its timeline event until the next loop iteration.
        if (video) sync(player)
        videoKey = if (video) songs[start].key else null
        onPlayRequested?.invoke()
        if (!video) {
            player.prepare()
            player.play()
        }
    }

    fun playRadio(seed: Song) {
        if (engine == null) {
            pending = null
            pendingRadio = seed
            return
        }
        val initial = relatedQueue(seed, emptyList(), library)
        play(listOf(seed) + initial)
        radioTitle = seed.title
        if (seed.isLocal || seed.artist.isBlank() || source == null || library?.dataSaver == true) return
        radio = scope?.launch {
            val found = findRelated(seed, source)
            val player = engine ?: return@launch
            // An old search must never replace an edited queue or a different track.
            if (found.isEmpty() || player.currentMediaItemIndex != 0 ||
                player.currentMediaItem?.mediaId != seed.encode() || player.mediaItemCount != initial.size + 1) return@launch
            val updated = relatedQueue(seed, found, library)
            if (updated.isNotEmpty() && updated != initial) {
                player.replaceMediaItems(1, player.mediaItemCount, updated.map(Song::mediaItem))
            }
        }
    }

    internal suspend fun similarSongs(seed: Song): List<Song> {
        if (seed.isLocal || seed.artist.isBlank() || source == null || library?.dataSaver == true) return emptyList()
        if (radioTitle == seed.title && queue.firstOrNull()?.key == seed.key) {
            radio?.join()
            return queue.drop(1)
        }
        return findRelated(seed, source)
    }

    fun move(from: Int, to: Int) {
        if (from !in queue.indices || to !in queue.indices || from == to) return
        radio?.cancel()
        engine?.moveMediaItem(from, to)
    }

    fun toggle() {
        val player = engine ?: return
        if (playing) player.pause()
        else {
            if (player.playbackState == Player.STATE_ENDED) player.seekToDefaultPosition(0)
            if (player.playbackState == Player.STATE_IDLE) player.prepare()
            player.play()
        }
    }

    fun add(song: Song) {
        radio?.cancel()
        if (queue.isEmpty()) playRadio(song) else engine?.addMediaItem(song.mediaItem())
    }

    fun forget(song: Song) {
        radio?.cancel()
        val player = engine ?: return
        queue.indices.reversed().filter { queue[it].key == song.key }.forEach(player::removeMediaItem)
    }

    fun go(to: Int) {
        val player = engine ?: return
        if (to !in queue.indices) return
        if (videoKey != null && !queue[to].isLocal) {
            if (to != index) {
                val shared = continuingAudio
                clearVideo()
                player.seekToDefaultPosition(to)
                sync(player)
                if (shared && player.playWhenReady) showVideo() else videoKey = queue[to].key
            }
            return
        }
        player.seekToDefaultPosition(to)
        if (player.playbackState == Player.STATE_IDLE) player.prepare()
        player.play()
    }

    fun skip(next: Boolean, restart: Boolean = true) {
        val player = engine ?: return
        if (videoKey == null && restart && !next && player.currentPosition > 3_000L) player.seekTo(0)
        else {
            val target = if (next) player.nextMediaItemIndex else player.previousMediaItemIndex
            go(if (target in queue.indices) target else if (next) 0 else queue.lastIndex)
        }
    }

    fun seek(time: Long) {
        engine?.seekTo(time.coerceIn(0L, duration.takeIf { it > 0 } ?: Long.MAX_VALUE))
        tick()
    }
    fun shuffle() { engine?.shuffleModeEnabled = !shuffled }
    fun cycleRepeat() {
        engine?.repeatMode = when (repeat) {
            Player.REPEAT_MODE_OFF -> Player.REPEAT_MODE_ALL
            Player.REPEAT_MODE_ALL -> Player.REPEAT_MODE_ONE
            else -> Player.REPEAT_MODE_OFF
        }
    }
}
