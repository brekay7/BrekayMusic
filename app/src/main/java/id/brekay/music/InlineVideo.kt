@file:androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)

package id.brekay.music

import android.content.pm.ActivityInfo
import android.view.KeyEvent
import android.view.TextureView
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Slider
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.stateDescription
import androidx.core.content.edit
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import kotlin.math.roundToInt
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import kotlinx.coroutines.*
import kotlinx.coroutines.android.asCoroutineDispatcher

@Composable
private fun ImmersiveVideo(enabled: Boolean, tv: Boolean) {
    val activity = androidx.activity.compose.LocalActivity.current
    val window = activity?.window
    DisposableEffect(enabled, window) {
        val previous = activity?.requestedOrientation
        val systemBars = WindowInsetsCompat.Type.systemBars()
        val controller = window?.let { WindowCompat.getInsetsController(it, it.decorView) }
        val behavior = controller?.systemBarsBehavior
        if (enabled) {
            controller?.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            controller?.hide(systemBars)
            if (!tv) activity?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
        }
        onDispose {
            if (enabled) {
                controller?.show(systemBars)
                if (behavior != null) controller.systemBarsBehavior = behavior
                if (!tv && previous != null) activity.requestedOrientation = previous
            }
        }
    }
}

internal class CoverVideo(
    val session: VideoSession,
    val full: Boolean,
    val fullscreen: () -> Unit,
    val leave: (resume: Boolean) -> Unit,
    val retry: () -> Unit,
    val pause: () -> Unit
) {
    val resumeAudio get() = session.resumeAudio

    fun toggle() {
        if (session.error && !session.followingAudio) retry() else session.transport(!session.requested)
    }
}

internal fun Playback.skipFromPlayer(video: CoverVideo?, next: Boolean) {
    if (video != null && (queue.size == 1 || !next && video.session.position > 3000)) {
        video.session.seek(0)
    } else skip(next)
}

// The player owns the session even when its cover changes size or the list scrolls.
@Composable
internal fun rememberCoverVideo(song: Song, playback: Playback, library: Library,
    load: ((Song) -> List<VideoVariant>)? = null): CoverVideo? {
    if (song.isLocal || playback.videoKey != song.key) return null
    val app = LocalContext.current.applicationContext as BrekayApp
    val tv = LocalTv.current
    val owner = LocalLifecycleOwner.current
    val pip = (androidx.activity.compose.LocalActivity.current as? MainActivity)?.pip
    var full by rememberSaveable(song.key) { mutableStateOf(false) }
    var attempt by remember(song.key) { mutableIntStateOf(0) }
    var offset by rememberSaveable(song.key) { mutableLongStateOf(playback.position) }
    val recording = remember(song, attempt, owner) { app.resolver.activeId(song) }
    val preparation = remember(song, attempt, owner) {
        if (load == null && attempt == 0 && playback.continuingAudio)
            app.videoPreparation?.ticket(song, recording) else null
    }
    val state = remember(song, attempt, owner) {
        VideoSession(videoDecoder(app, preparation?.video?.ready == true), app.videoData(),
            offset, playback, app.videoSync, recording, preparation)
    }
    val clip = state.selected?.clip
    LaunchedEffect(state, clip, state.matchAttempt, state.manual, state.error) {
        if (clip != null && !song.podcast && !state.manual && !state.error) {
            state.align(clip) { app.soundTrace }
        }
    }
    fun save() {
        state.tick()
        offset = state.position
        if (!state.followingAudio && playback.song?.key == song.key && !playback.playing && state.frame) playback.seek(offset)
    }
    fun leave(resume: Boolean) {
        state.returnToAudio(resume)
        offset = state.position
    }
    BackHandler { if (full) full = false else leave(state.resumeAudio) }
    ImmersiveVideo(full, tv)
    LaunchedEffect(pip, state, state.pipReady, state.aspect, state.requested) { pip?.update(state) }
    DisposableEffect(state, owner, pip) {
        pip?.attach(state)
        val observer = LifecycleEventObserver { _, event ->
            // Auto-enter on Android 12+ may finish after ON_PAUSE. ON_STOP catches
            // denied PiP, screen lock, and windows that are no longer visible.
            if (playback.videoKey == song.key) when (event) {
                Lifecycle.Event.ON_PAUSE -> if (pip?.keepVideoOnPause() != true) leave(state.resumeAudio)
                Lifecycle.Event.ON_STOP -> if (pip?.keepVideoOnStop() != true) leave(state.resumeAudio)
                else -> Unit
            }
        }
        owner.lifecycle.addObserver(observer)
        onDispose {
            owner.lifecycle.removeObserver(observer)
            pip?.detach(state)
            state.release()
        }
    }
    LaunchedEffect(state) {
        // Only wait for stream metadata. Audio matching can finish independently.
        val options = preparation?.variants().orEmpty().ifEmpty {
            loadVideoOptions(song, load ?: app.source::clips)
        }
        // The extractor may complete on a worker. Only touch Media3 on its own looper.
        withContext(android.os.Handler(state.player.applicationLooper).asCoroutineDispatcher()) {
            ensureActive()
            state.load(options, if (library.dataSaver) 360 else if (tv) 720 else 480)
        }
    }
    LaunchedEffect(state, state.selected, state.frame, state.requested, state.buffering) {
        if (state.selected != null && state.requested && (!state.frame || state.buffering)) {
            delay(14_000)
            if (state.requested && (!state.frame || state.buffering)) state.unavailable()
        }
    }
    var counted by remember(song.key) { mutableStateOf(state.followingAudio) }
    LaunchedEffect(state, state.playing, state.frame) {
        if (state.playing && state.frame && !counted) {
            counted = true
            library.played(song)
        }
    }
    LaunchedEffect(state, state.playing, state.followingAudio) {
        if (state.playing || state.followingAudio) while (isActive) {
            state.tick()
            offset = state.position
            delay(250)
        }
    }
    return CoverVideo(state, full || LocalPip.current, { full = !full }, ::leave, { attempt++ }) {
        save()
        state.transport(false)
    }
}

@Composable
internal fun InlineVideo(video: CoverVideo, modifier: Modifier) {
    key(video.session) {
        VideoSurface(video.session, modifier, video.full, video.fullscreen,
            { video.leave(video.session.error || video.resumeAudio) }, video.retry)
    }
}

@Composable
private fun VideoSurface(state: VideoSession, modifier: Modifier, full: Boolean,
    fullscreen: () -> Unit, listen: () -> Unit, retry: () -> Unit) {
    val tv = LocalTv.current
    val mini = LocalPip.current
    val host = (androidx.activity.compose.LocalActivity.current as? MainActivity)?.pip
    var visible by remember { mutableStateOf(true) }
    var panel by remember { mutableStateOf<VideoPanel?>(null) }
    val tracks = state.selected?.captions.orEmpty()
    val context = LocalContext.current.applicationContext
    val prefs = remember(context) { context.getSharedPreferences("captions", 0) }
    var enabled by remember { mutableStateOf(prefs.getBoolean("enabled", true)) }
    var chosen by remember(tracks) { mutableStateOf(tracks.firstOrNull()) }
    val track = chosen.takeIf { enabled }
    var lines by remember(track) { mutableStateOf(emptyList<CaptionLine>()) }
    var message by remember { mutableStateOf<String?>(null) }
    fun choose(next: CaptionTrack?) {
        enabled = next != null
        if (next != null) chosen = next
        prefs.edit { putBoolean("enabled", enabled) }
        message = next?.label ?: "Takarir nonaktif"
    }
    LaunchedEffect(track) {
        if (track != null) {
            lines = try {
                runInterruptible(Dispatchers.IO) { fetchCaptions(track) }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) { emptyList() }
            if (lines.isEmpty()) message = "Takarir gagal dimuat"
        }
    }
    LaunchedEffect(message) { if (message != null) { delay(1800); message = null } }
    BackHandler(panel != null) { panel = if (panel == VideoPanel.MAIN) null else VideoPanel.MAIN }
    LaunchedEffect(state.error) { if (state.error) panel = null }
    var interaction by remember { mutableIntStateOf(0) }
    var dragging by remember { mutableStateOf(false) }
    val waiting = state.requested && (!state.frame || state.buffering)
    var showSpinner by remember { mutableStateOf(false) }
    LaunchedEffect(waiting) {
        if (waiting) delay(220)
        showSpinner = waiting
    }
    val controls = !mini && (panel != null || visible || !state.playing || dragging || state.error || state.buffering || !state.frame)
    LaunchedEffect(mini) { if (mini) { panel = null; message = null; dragging = false } }
    val focus = remember { FocusRequester() }
    fun reveal() { visible = true; interaction++ }
    LaunchedEffect(controls, interaction, state.playing, dragging, full, panel) {
        if (controls && state.playing && !dragging && panel == null) {
            delay(3500)
            visible = false
        }
    }
    var hasFocus by remember { mutableStateOf(false) }
    LaunchedEffect(state.error, full, controls, panel, mini) {
        if (tv && !mini && (full || hasFocus || visible)) {
            withFrameNanos { }
            focus.requestFocus()
        }
    }
    Box(modifier.background(Color.Black).onFocusChanged { hasFocus = it.hasFocus }.onPreviewKeyEvent { event ->
        val key = event.nativeKeyEvent
        val down = key.action == KeyEvent.ACTION_DOWN
        val code = key.keyCode
        val hidden = !controls
        if (down) reveal()
        val command = videoCommand(code, hidden && full) ?: return@onPreviewKeyEvent false
        if (down && key.repeatCount == 0) when (command) {
            VideoKey.TOGGLE -> state.transport(!state.requested)
            VideoKey.PLAY -> state.transport(true)
            VideoKey.PAUSE -> state.transport(false)
            VideoKey.FORWARD -> state.seek(state.position + 10000)
            VideoKey.REWIND -> state.seek(state.position - 10000)
            VideoKey.FASTER -> state.rate(1)
            VideoKey.SLOWER -> state.rate(-1)
        }
        true
    }.then(if (!controls && tv) Modifier.focusRequester(focus).focusable() else Modifier), Alignment.Center) {
        if (!state.error) {
            AndroidView(factory = { context ->
                TextureView(context).apply {
                    isOpaque = true
                    state.player.setVideoTextureView(this)
                }
            }, modifier = Modifier.aspectRatio(state.aspect).onGloballyPositioned {
                if (!mini && host != null) {
                    val area = it.boundsInWindow()
                    host.bounds(android.graphics.Rect(area.left.roundToInt(), area.top.roundToInt(),
                        area.right.roundToInt(), area.bottom.roundToInt()))
                }
            }, onRelease = {
                it.keepScreenOn = false
                state.detach(it)
            }, update = { it.keepScreenOn = state.playing })
            if (!mini && panel == null) Box(Modifier.matchParentSize().pointerInput(state) {
                detectTapGestures(onTap = { if (visible) visible = false else reveal() },
                    onDoubleTap = { point ->
                        reveal()
                        val forward = point.x >= size.width / 2
                        message = if (forward) "+10 detik" else "−10 detik"
                        state.seek(state.position + if (forward) 10000 else -10000)
                    })
            })
        }
        if (state.error) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Label("Video belum bisa diputar", 15, Heavy)
                if (state.followingAudio && state.requested) Label("Audio tetap diputar", 12, color = Grey)
                Spacer(Modifier.height(10.dp))
                Row(Modifier.focusRequester(focus), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    TvButton("Coba lagi", click = retry)
                    TvButton("Dengarkan", click = listen)
                }
            }
        } else if (!mini && panel != null) {
            Box(Modifier.matchParentSize().then(if (full) Modifier.safeDrawingPadding() else Modifier)) {
                VideoSettings(state, requireNotNull(panel), focus, tracks, track, ::choose) {
                    panel = it
                    reveal()
                }
            }
        } else if (controls) {
            val shade = Color.Black.copy(.68f)
            Box(Modifier.matchParentSize().background(Brush.verticalGradient(listOf(shade,
                Color.Black.copy(.10f), shade))).then(if (full) Modifier.safeDrawingPadding() else Modifier)) {
                Row(Modifier.align(Alignment.TopCenter).fillMaxWidth().padding(horizontal = 4.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    Action(R.drawable.ic_headset, "Beralih ke audio", 22, click = listen)
                    Spacer(Modifier.weight(1f))
                    val active = track != null && lines.isNotEmpty()
                    Box(Modifier.size(48.dp).tvFocus(true).semantics {
                        contentDescription = "Takarir otomatis"
                        stateDescription = when {
                            state.selected == null -> "Memuat"
                            tracks.isEmpty() -> "Tidak tersedia"
                            active -> track?.label.orEmpty()
                            else -> "Nonaktif"
                        }
                    }.clickable {
                        reveal()
                        if (tracks.isEmpty()) message = if (state.selected == null) "Memuat video…" else "Takarir tidak tersedia"
                        else choose(if (enabled) null else chosen ?: tracks.first())
                    }, Alignment.Center) {
                        val ink = if (active) White else if (tracks.isEmpty()) Grey else White
                        val shape = RoundedCornerShape(3.dp)
                        Box(Modifier.size(26.dp, 18.dp).clip(shape).border(1.6.dp, ink, shape)
                            .background(if (active) White else Color.Transparent), Alignment.Center) {
                            Label("CC", 11, Heavy, if (active) Black else ink)
                        }
                    }
                    Action(R.drawable.ic_settings, "Setelan video", 23) { reveal(); panel = VideoPanel.MAIN }
                }
                Row(Modifier.align(Alignment.Center), verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(26.dp)) {
                    VideoJump(-1) { step, speed ->
                        reveal()
                        if (speed) { state.rate(step); message = speedLabel(state.speed) }
                        else state.seek(state.position + step * 10000)
                    }
                    Box(Modifier.focusRequester(focus).size(50.dp).clip(CircleShape)
                        .background(Black.copy(.7f)).tvFocus(true).clickable {
                            reveal()
                            state.transport(!state.requested)
                        }, Alignment.Center) {
                        if (waiting && showSpinner)
                            CircularProgressIndicator(Modifier.size(43.dp), color = Accent, strokeWidth = 2.dp)
                        Glyph(if (state.requested) R.drawable.ic_pause else R.drawable.ic_play_arrow,
                            if (state.requested) "Jeda video" else "Putar video", 32)
                    }
                    VideoJump(1) { step, speed ->
                        reveal()
                        if (speed) { state.rate(step); message = speedLabel(state.speed) }
                        else state.seek(state.position + step * 10000)
                    }
                }
                VideoProgress(state, Modifier.align(Alignment.BottomCenter), full, fullscreen) { dragging = it; reveal() }
            }
        }
        if (!state.error && panel == null) {
            val info = message.takeUnless { mini }
            if (info != null) Label(info, 12, Bold, modifier = Modifier.align(Alignment.TopCenter)
                .padding(top = 44.dp).background(Black.copy(.9f), RoundedCornerShape(8.dp))
                .padding(horizontal = 12.dp, vertical = 4.dp))
            if (state.frame && lines.isNotEmpty()) {
                CaptionOverlay(state, lines, full, controls, Modifier.align(Alignment.BottomCenter))
            }
        }
    }
}

internal enum class VideoKey { TOGGLE, PLAY, PAUSE, FORWARD, REWIND, FASTER, SLOWER }

internal fun videoCommand(code: Int, immersive: Boolean): VideoKey? = when (code) {
    KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE, KeyEvent.KEYCODE_HEADSETHOOK -> VideoKey.TOGGLE
    KeyEvent.KEYCODE_MEDIA_PLAY -> VideoKey.PLAY
    KeyEvent.KEYCODE_MEDIA_PAUSE -> VideoKey.PAUSE
    KeyEvent.KEYCODE_MEDIA_FAST_FORWARD -> VideoKey.FORWARD
    KeyEvent.KEYCODE_MEDIA_REWIND -> VideoKey.REWIND
    KeyEvent.KEYCODE_DPAD_LEFT -> if (immersive) VideoKey.REWIND else null
    KeyEvent.KEYCODE_DPAD_RIGHT -> if (immersive) VideoKey.FORWARD else null
    KeyEvent.KEYCODE_DPAD_UP -> if (immersive) VideoKey.FASTER else null
    KeyEvent.KEYCODE_DPAD_DOWN -> if (immersive) VideoKey.SLOWER else null
    KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER -> if (immersive) VideoKey.TOGGLE else null
    else -> null
}

@Composable
private fun CaptionOverlay(state: VideoSession, lines: List<CaptionLine>, full: Boolean, controls: Boolean,
    modifier: Modifier) {
    val text by remember(lines, state) { derivedStateOf { lines.lineAt(state.captionTime) } }
    val size = if (LocalPip.current && !LocalTv.current) 11 else if (full) 21 else if (LocalTv.current) 16 else 13
    text?.let {
        Label(it, size, Bold, White, modifier.padding(horizontal = 10.dp, vertical = if (controls) 45.dp else 9.dp)
            .background(Color.Black.copy(.78f), RoundedCornerShape(4.dp)).padding(horizontal = 6.dp, vertical = 2.dp),
            lines = if (full) 3 else 2, center = true)
    }
}

@Composable
internal fun VideoJump(step: Int, command: (Int, Boolean) -> Unit) {
    Box(Modifier.size(48.dp).clip(CircleShape).tvFocus(true)
        .semantics { contentDescription = if (step > 0) "Maju 10 detik" else "Mundur 10 detik" }
        .combinedClickable(onClick = { command(step, false) }, onDoubleClick = { command(step, true) }),
        contentAlignment = Alignment.Center) {
        Box(Modifier.graphicsLayer { scaleX = step.toFloat() }) { Glyph(R.drawable.ic_jump, size = 32) }
        Label("10", 11, Heavy, modifier = Modifier.padding(top = 3.dp))
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun VideoProgress(state: VideoSession, modifier: Modifier, full: Boolean, fullscreen: () -> Unit,
    dragging: (Boolean) -> Unit) {
    var drag by remember { mutableStateOf<Float?>(null) }
    val duration = state.duration.takeIf { it > 0 } ?: state.audioDuration
    val current = drag?.toLong() ?: state.position
    val limit = duration.coerceAtLeast(1L).toFloat()
    val progress = if (duration > 0) current.toFloat().coerceIn(0f, limit) else 0f
    Row(modifier.fillMaxWidth().padding(start = 12.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Label(clock(current) + " / " + if (duration > 0) clock(duration) else "–:––", 12, Bold)
        Spacer(Modifier.width(9.dp))
        Slider(progress,
            onValueChange = { drag = it; dragging(true) }, enabled = state.duration > 0,
            onValueChangeFinished = { drag?.let { state.seek(it.toLong()) }; drag = null; dragging(false) },
            valueRange = 0f..limit, modifier = Modifier.weight(1f)
                .semantics { contentDescription = "Posisi video" },
            thumb = { Box(Modifier.size(if (drag != null) 16.dp else 10.dp).background(Accent, CircleShape)) },
            track = {
                Box(Modifier.fillMaxWidth().height(3.dp).background(White.copy(.35f), CircleShape)) {
                    Box(Modifier.fillMaxHeight().fillMaxWidth(progress / limit).background(Accent, CircleShape))
                }
            })
        Action(if (full) R.drawable.ic_restore else R.drawable.ic_fullscreen,
            if (full) "Keluar layar penuh" else "Layar penuh", size = 24, click = fullscreen)
    }
}
