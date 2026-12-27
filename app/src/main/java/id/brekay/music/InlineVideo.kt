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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.pointer.pointerInput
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

// Lives inside FullPlayer/TvPlayer. Resizing reuses the texture, decoder and playback clock.
@Composable
internal fun InlineVideo(song: Song, playback: Playback, library: Library, onArtist: (Song) -> Unit,
    collapse: () -> Unit, load: ((Song) -> List<VideoVariant>)? = null) {
    val app = LocalContext.current.applicationContext as BrekayApp
    val tv = LocalTv.current
    val owner = LocalLifecycleOwner.current
    var full by rememberSaveable(song.key) { mutableStateOf(false) }
    var attempt by remember(song.key) { mutableIntStateOf(0) }
    var offset by rememberSaveable(song.key) { mutableLongStateOf(playback.position) }
    val state = remember(song, attempt, owner) { VideoSession(videoDecoder(app), app.videoData(), offset) }
    fun save() {
        state.tick()
        offset = state.position
        if (playback.song?.key == song.key && !playback.playing && state.frame) playback.seek(offset)
    }
    fun leave(resume: Boolean) {
        save()
        state.transport(false)
        playback.stopVideo(resume)
    }
    BackHandler { if (full) full = false else leave(false) }
    ImmersiveVideo(full, tv)
    DisposableEffect(state, owner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_PAUSE) {
                save()
                state.transport(false)
            }
        }
        owner.lifecycle.addObserver(observer)
        onDispose {
            owner.lifecycle.removeObserver(observer)
            state.release()
        }
    }
    LaunchedEffect(state) {
        val options = withTimeoutOrNull(25_000) {
            runInterruptible(Dispatchers.IO) {
                runCatching { load?.invoke(song) ?: app.source.clips(song) }.getOrDefault(emptyList())
            }
        }.orEmpty()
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
    var counted by remember(song.key) { mutableStateOf(false) }
    LaunchedEffect(state, state.playing, state.frame) {
        if (state.playing && state.frame) {
            if (!counted) {
                counted = true
                library.played(song)
            }
            while (isActive) {
                state.tick()
                offset = state.position
                delay(750)
            }
        }
    }
    Column(Modifier.fillMaxSize().then(if (full) Modifier.background(Color.Black) else
        Modifier.safeDrawingPadding().padding(horizontal = if (tv) 42.dp else 0.dp)),
        horizontalAlignment = Alignment.CenterHorizontally) {
        if (!full) {
            Row(Modifier.widthIn(max = 880.dp).fillMaxWidth().height(52.dp).padding(horizontal = 6.dp),
                verticalAlignment = Alignment.CenterVertically) {
                Action(R.drawable.ic_expand_more, "Tutup pemutar", 30) { leave(false); collapse() }
                Label(if (song.podcast) "PODCAST" else "VIDEO MUSIK", 12, Bold, modifier = Modifier.weight(1f),
                    center = true, spacing = 1.5)
                LikeAction(song, library, LocalPlayerColors.current.accent)
            }
        }
        val frame = when {
            full -> Modifier.fillMaxSize()
            tv -> Modifier.weight(1f).aspectRatio(16f / 9f).clip(RoundedCornerShape(14.dp))
            else -> Modifier.widthIn(max = 720.dp).fillMaxWidth().heightIn(max = androidx.compose.ui.platform.LocalConfiguration.current.screenHeightDp.dp * .60f)
        }
        BoxWithConstraints(frame, contentAlignment = Alignment.TopCenter) {
            val bounds = if (full || tv) Modifier.fillMaxSize()
                else Modifier.fillMaxWidth().height((maxWidth * 9 / 16).coerceAtMost(maxHeight))
            key(state) {
                VideoSurface(state, bounds, full, { full = !full }, { leave(true) }, { attempt++ })
            }
        }
        if (!full) {
            Column(Modifier.widthIn(max = 820.dp).fillMaxWidth().verticalScroll(rememberScrollState())
                .padding(horizontal = 18.dp, vertical = if (tv) 6.dp else 18.dp)) {
                Label(song.title, if (tv) 20 else 22, Heavy, lines = if (tv) 1 else 3)
                val open = { save(); state.transport(false); onArtist(song) }
                if (song.podcast) ChannelLink(song, open) else ArtistLink(song, 16, { open() })
                if (!tv && playback.index < playback.queue.lastIndex) {
                    Spacer(Modifier.height(16.dp))
                    Label("Berikutnya", 18, Heavy)
                    playback.queue.drop(playback.index + 1).take(5).forEachIndexed { i, next ->
                        SongRow(next, false, { playback.watch(playback.queue, playback.index + i + 1) }) {
                            Glyph(R.drawable.ic_video, "Tonton ${next.title}", 22, Accent)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun VideoSurface(state: VideoSession, modifier: Modifier, full: Boolean,
    fullscreen: () -> Unit, listen: () -> Unit, retry: () -> Unit) {
    val tv = LocalTv.current
    var visible by remember { mutableStateOf(true) }
    var interaction by remember { mutableIntStateOf(0) }
    var dragging by remember { mutableStateOf(false) }
    val controls = visible || !state.playing || dragging || state.error || state.buffering || !state.frame
    val focus = remember { FocusRequester() }
    fun reveal() { visible = true; interaction++ }
    LaunchedEffect(controls, interaction, state.playing, dragging, full) {
        if (controls && state.playing && !dragging) {
            delay(3500)
            visible = false
        }
    }
    LaunchedEffect(state.error, full, controls) {
        if (tv) {
            withFrameNanos { }
            focus.requestFocus()
        }
    }
    Box(modifier.background(Color.Black).onPreviewKeyEvent { event ->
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
            }, modifier = Modifier.aspectRatio(state.aspect), update = { it.keepScreenOn = state.playing })
            Box(Modifier.matchParentSize().pointerInput(state) {
                detectTapGestures(onTap = { if (visible) visible = false else reveal() },
                    onDoubleTap = { point ->
                        reveal()
                        state.seek(state.position + if (point.x < size.width / 2) -10000 else 10000)
                    })
            })
        }
        if (state.error) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Label("Video belum bisa diputar", 16, Heavy)
                Spacer(Modifier.height(10.dp))
                Row(Modifier.focusRequester(focus), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    TvButton("Coba lagi", click = retry)
                    TvButton("Dengarkan", click = listen)
                }
            }
        } else if (controls) {
            Box(Modifier.matchParentSize().background(Color.Black.copy(.43f))
                .then(if (full) Modifier.safeDrawingPadding() else Modifier)) {
                Row(Modifier.align(Alignment.TopCenter).fillMaxWidth().padding(horizontal = 5.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    VideoChip("Audio", "Beralih ke audio", listen)
                    Spacer(Modifier.weight(1f))
                    val variants = remember(state.choices) { state.choices.distinctBy { it.height }.sortedBy { it.height } }
                    val selected = state.selected
                    if (selected != null) {
                        VideoChip("${selected.height}p", "Kualitas video") {
                            reveal()
                            if (variants.size > 1) {
                                val i = variants.indexOfFirst { it.height == selected.height }
                                state.select(variants[(i + 1) % variants.size])
                            }
                        }
                    }
                    VideoChip(state.speed.toString().removeSuffix(".0") + "×", "Kecepatan video") {
                        reveal()
                        state.rate(if (state.speed == videoRates.last()) -videoRates.size else 1)
                    }
                    Action(if (full) R.drawable.ic_restore else R.drawable.ic_fullscreen,
                        if (full) "Keluar layar penuh" else "Layar penuh", click = fullscreen)
                }
                Row(Modifier.align(Alignment.Center), verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(26.dp)) {
                    VideoJump(-1) { step, speed ->
                        reveal()
                        if (speed) state.rate(step) else state.seek(state.position + step * 10000)
                    }
                    Box(Modifier.focusRequester(focus).size(50.dp).clip(CircleShape)
                        .background(Black.copy(.7f)).tvFocus(true).clickable {
                            reveal()
                            state.transport(!state.requested)
                        }, Alignment.Center) {
                        if (state.requested && (!state.frame || state.buffering))
                            CircularProgressIndicator(Modifier.size(43.dp), color = Accent, strokeWidth = 2.dp)
                        Glyph(if (state.requested) R.drawable.ic_pause else R.drawable.ic_play_arrow,
                            if (state.requested) "Jeda video" else "Putar video", 32)
                    }
                    VideoJump(1) { step, speed ->
                        reveal()
                        if (speed) state.rate(step) else state.seek(state.position + step * 10000)
                    }
                }
                VideoProgress(state, Modifier.align(Alignment.BottomCenter)) { dragging = it; reveal() }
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
private fun VideoChip(text: String, label: String, action: () -> Unit) {
    Box(Modifier.padding(4.dp).height(36.dp).clip(CircleShape).background(Black.copy(.62f))
        .tvFocus(true).semantics { contentDescription = label }.clickable(onClick = action)
        .padding(horizontal = 12.dp), Alignment.Center) { Label(text, 13, Heavy) }
}

@Composable
internal fun VideoJump(step: Int, command: (Int, Boolean) -> Unit) {
    Box(Modifier.height(46.dp).clip(CircleShape).background(Black.copy(.56f)).tvFocus(true)
        .combinedClickable(onClick = { command(step, false) }, onDoubleClick = { command(step, true) })
        .padding(horizontal = 10.dp), contentAlignment = Alignment.Center) {
        Label(if (step > 0) "+10 dtk" else "−10 dtk", 12, Bold)
    }
}

@Composable
private fun VideoProgress(state: VideoSession, modifier: Modifier, dragging: (Boolean) -> Unit) {
    var drag by remember { mutableStateOf<Float?>(null) }
    val duration = state.duration
    val current = drag?.toLong() ?: state.position
    Row(modifier.fillMaxWidth().padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        Label(clock(current) + " / " + if (duration > 0) clock(duration) else "–:––", 12, Bold)
        Slider(current.toFloat().coerceIn(0f, duration.coerceAtLeast(1).toFloat()),
            onValueChange = { drag = it; dragging(true) }, enabled = duration > 0,
            onValueChangeFinished = { drag?.let { state.seek(it.toLong()) }; drag = null; dragging(false) },
            valueRange = 0f..duration.coerceAtLeast(1).toFloat(), modifier = Modifier.weight(1f)
                .semantics { contentDescription = "Posisi video" },
            colors = SliderDefaults.colors(thumbColor = Accent, activeTrackColor = Accent, inactiveTrackColor = White.copy(.35f)))
    }
}
