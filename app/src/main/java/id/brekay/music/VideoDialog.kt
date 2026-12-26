package id.brekay.music

import android.content.Intent
import android.content.pm.ActivityInfo
import androidx.activity.compose.BackHandler
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.window.DialogWindowProvider
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import android.net.Uri
import android.view.KeyEvent
import android.webkit.WebView
import android.widget.Toast
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

private fun VideoState?.positionOr(default: Long): Long =
    if (this?.started == true) (seconds * 1000).toLong() else default

internal fun videoCommand(code: Int, playing: Boolean, full: Boolean): String? = when (code) {
    KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE, KeyEvent.KEYCODE_HEADSETHOOK -> "toggle()"
    KeyEvent.KEYCODE_MEDIA_PLAY -> "player.playVideo()"
    KeyEvent.KEYCODE_MEDIA_PAUSE -> "player.pauseVideo()"
    KeyEvent.KEYCODE_MEDIA_FAST_FORWARD -> "jump(10)"
    KeyEvent.KEYCODE_MEDIA_REWIND -> "jump(-10)"
    KeyEvent.KEYCODE_DPAD_LEFT -> if (full) "jump(-10)" else null
    KeyEvent.KEYCODE_DPAD_RIGHT -> if (full) "jump(10)" else null
    KeyEvent.KEYCODE_DPAD_UP -> if (full) "rate(1)" else null
    KeyEvent.KEYCODE_DPAD_DOWN -> if (full) "rate(-1)" else null
    KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_DPAD_CENTER -> if (!full) null
        else if (playing) "player.pauseVideo()" else "player.playVideo()"
    else -> null
}

@Composable
internal fun VideoDialog(song: Song, playback: Playback, close: () -> Unit) {
    Dialog(onDismissRequest = close,
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        VideoStage(song, playback, music = false, close = close)
    }
}

@Composable
private fun ImmersiveVideo(enabled: Boolean, tv: Boolean) {
    val view = LocalView.current
    val activity = androidx.activity.compose.LocalActivity.current
    val window = (view.parent as? DialogWindowProvider)?.window ?: activity?.window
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

@Composable
internal fun VideoStage(song: Song, playback: Playback, music: Boolean, close: () -> Unit) {
    val app = LocalContext.current.applicationContext as BrekayApp
    var selected by remember(song.key) { mutableStateOf(song) }
    var channel by remember(song.key) { mutableStateOf(false) }
    val saved = androidx.compose.runtime.saveable.rememberSaveableStateHolder()
    if (channel) {
        PodcastChannel(selected, { channel = false }, { selected = it; channel = false },
            { tracks, index -> close(); playback.play(tracks, index) }, app.source::moreFrom)
    } else saved.SaveableStateProvider(selected.key) {
        VideoContent(selected, playback, music && selected.key == song.key, { channel = true }, close)
    }
}

@Composable
private fun VideoContent(song: Song, playback: Playback, music: Boolean, openChannel: () -> Unit, close: () -> Unit) {
    val context = LocalContext.current
    val app = context.applicationContext as BrekayApp
    val tv = LocalTv.current
    var full by rememberSaveable(song.key) { mutableStateOf(false) }
    var start by rememberSaveable(song.key) {
        mutableLongStateOf(if (song.key == playback.song?.key) playback.position else 0)
    }
    var attempt by remember { mutableIntStateOf(0) }
    var id by remember(song.key) { mutableStateOf<String?>(null) }
    var error by remember(song.key) { mutableStateOf<String?>(null) }
    var video by remember(song.key) { mutableStateOf<VideoState?>(null) }
    var browser by remember { mutableStateOf<WebView?>(null) }
    LaunchedEffect(playback.playing, song.key) { if (playback.playing) playback.toggle() }
    LaunchedEffect(song.key, attempt) {
        id = null
        video = null
        error = null
        id = withContext(Dispatchers.IO) {
            val direct = song.videoId.takeIf(youtubeId::matches)
            val clip = if (music && !song.podcast && (direct != null || song.videoId.isBlank()))
                runCatching { app.source.musicVideo(song) }.getOrNull() else null
            clip ?: direct ?: runCatching { resolve(song, app.source).videoId }.getOrNull()?.takeIf(youtubeId::matches)
        }
        if (id == null) error = "Video untuk lagu ini belum ditemukan."
    }

    val exit = {
        if (song.key == playback.song?.key && video?.started == true) playback.seek(video.positionOr(start))
        close()
    }
    fun command(script: String) {
        browser?.evaluateJavascript("if(window.ready){$script}", null)
    }
    fun external() {
        command("player.pauseVideo()")
        val videoId = id
        val link = if (videoId == null)
            "https://www.youtube.com/results?search_query=" + Uri.encode("${song.artist} ${song.title}")
        else "https://www.youtube.com/watch?v=$videoId&t=${video.positionOr(start)/1000}s"
        runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(link))) }
            .onFailure { Toast.makeText(context, "Aplikasi video tidak tersedia.", Toast.LENGTH_SHORT).show() }
    }
    BackHandler { if (full) full = false else exit() }
    ImmersiveVideo(full, tv)
    Box(Modifier.fillMaxSize().background(Color.Black)) {
        val focus = remember { FocusRequester() }
        val problem = error
        val state = video
        val expanded = full && problem == null
        val colors = LocalPlayerColors.current
        BoxWithConstraints(Modifier.fillMaxSize()
            .then(if (expanded) Modifier else Modifier.coverBackground(colors).safeDrawingPadding())
            .onPreviewKeyEvent {
            val event = it.nativeKeyEvent
            val script = videoCommand(event.keyCode, state?.playing == true, expanded)
                ?: return@onPreviewKeyEvent false
            if (event.action == KeyEvent.ACTION_DOWN && event.repeatCount == 0) command(script)
            true
        }) {
            val landscape = maxWidth > maxHeight
            val compact = maxHeight < 364.dp
            Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally) {
                if (!expanded && (!compact || problem != null || song.podcast)) Row(Modifier.fillMaxWidth().padding(horizontal = if (tv) 28.dp else 8.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    Action(R.drawable.ic_arrow_back, "Tutup video", click = exit)
                    if (song.podcast && (landscape || problem != null)) Box(Modifier.weight(1f)) { ChannelLink(song, openChannel) }
                    else Label(if (landscape || problem != null) song.title else if (music) "SEDANG DIPUTAR" else "PODCAST", 15, Heavy, modifier = Modifier.weight(1f))
                    TvButton("YouTube ↗", click = ::external)
                }
                BoxWithConstraints(Modifier.fillMaxWidth().weight(1f), contentAlignment = Alignment.Center) {
                    val videoId = id
                    if (problem != null) {
                        Column(Modifier.padding(horizontal = 20.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                            Label(problem, 15, Bold, lines = 3, center = true)
                            Spacer(Modifier.height(12.dp))
                            Row(Modifier.focusRequester(focus), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                TvButton("Coba lagi") { attempt++ }
                                TvButton("Buka YouTube", click = ::external)
                            }
                        }
                    } else if (videoId == null) CircularProgressIndicator(color = Accent)
                    else key(videoId, attempt) {
                        val frame = if (expanded || landscape) Modifier.fillMaxSize() else
                            Modifier.fillMaxWidth().height((maxWidth * .5625f).coerceAtLeast(210.dp))
                        VideoSurface(videoId, start, frame.background(Color.Black), { browser = it }, {
                            video = it
                            if (it.started) start = it.positionOr(start)
                        }) {
                            full = false
                            error = it
                        }
                    }
                }
                if (problem == null && !expanded) {
                    if (!landscape) {
                        Label(song.title, 23, Heavy, modifier = Modifier.padding(horizontal = 20.dp), lines = 2, center = true)
                        if (song.podcast) ChannelLink(song, openChannel)
                        else Label(song.artist, 14, Bold, Grey, Modifier.padding(horizontal = 14.dp))
                        Spacer(Modifier.height(10.dp))
                    }
                    Row(Modifier.widthIn(max = 580.dp).fillMaxWidth().padding(horizontal = 8.dp),
                        horizontalArrangement = Arrangement.SpaceEvenly, verticalAlignment = Alignment.CenterVertically) {
                        if (compact && !song.podcast) Action(R.drawable.ic_arrow_back, "Tutup video", click = exit)
                        VideoJump(-1, ::command)
                        SpeedButton(-1, state, ::command)
                        Box(Modifier.focusRequester(focus).size(48.dp).clip(CircleShape).background(colors.controls)
                            .tvFocus(true).clickable { command("toggle()") }, contentAlignment = Alignment.Center) {
                            if (state == null) CircularProgressIndicator(Modifier.size(20.dp), Black, 2.dp)
                            else if (state.playing) Glyph(R.drawable.ic_pause, "Jeda video", 29, Black)
                            else Glyph(R.drawable.ic_play_arrow, "Putar video", 29, Black)
                        }
                        SpeedButton(1, state, ::command)
                        VideoJump(1, ::command)
                        if (compact) TvButton("Layar penuh") { full = true }
                    }
                    if (!compact) Row(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.Center) {
                        Label(state?.speed ?: "…", 14, Heavy, colors.accent)
                        Spacer(Modifier.width(16.dp))
                        Label((state?.quality ?: "Kualitas") + " di ⚙ video", 12, Bold, Grey)
                        Spacer(Modifier.width(16.dp))
                        TvButton("Layar penuh") { full = true }
                    }
                    if (music && !compact) Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        Action(R.drawable.ic_skip_previous, "Sebelumnya", 28) { playback.skip(false, false) }
                        TvButton("Kembali ke audio", click = exit)
                        Action(R.drawable.ic_skip_next, "Berikutnya", 28) { playback.skip(true) }
                    }
                    if (!landscape || tv) Label(
                        if (tv) "Saat diperbesar, ← → geser 10 detik, ↑ ↓ atur kecepatan, OK putar atau jeda"
                        else "Ketuk dua kali −10 dtk untuk lebih lambat\natau +10 dtk untuk lebih cepat.",
                        12, color = Grey, modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                        lines = 2, center = true)
                }
            }
            // In expanded TV mode keep a focus target outside the iframe for remote keys.
            if (expanded && tv) Box(Modifier.size(1.dp).focusRequester(focus).focusable())
        }
        LaunchedEffect(expanded, problem, tv) {
            if (tv) {
                withFrameNanos { }
                focus.requestFocus()
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun VideoJump(step: Int, command: (String) -> Unit) {
    Box(Modifier.height(46.dp).clip(CircleShape).background(White.copy(.1f)).tvFocus(true)
        .combinedClickable(
            onClick = { command("jump(${step * 10})") },
            onDoubleClick = { command("rate($step)") }
        ).padding(horizontal = 10.dp), contentAlignment = Alignment.Center) {
        Label(if (step > 0) "+10 dtk" else "−10 dtk", 12, Bold)
    }
}

@Composable
private fun SpeedButton(step: Int, state: VideoState?, command: (String) -> Unit) {
    val active = state?.allows(step) == true
    Box(Modifier.size(46.dp).clip(CircleShape).tvFocus(true)
        .semantics { contentDescription = if (step > 0) "Percepat video" else "Perlambat video" }
        .clickable(enabled = active) { command("rate($step)") }, contentAlignment = Alignment.Center) {
        Label(if (step > 0) "+" else "−", 22, Heavy, if (active) White else Grey.copy(.35f))
    }
}

@Composable
private fun VideoSurface(id: String, start: Long, modifier: Modifier, attach: (WebView?) -> Unit,
    update: (VideoState) -> Unit, fail: (String) -> Unit) {
    val owner = LocalLifecycleOwner.current
    var web by remember { mutableStateOf<WebView?>(null) }
    var broken by remember(owner) { mutableStateOf(false) }
    val context = LocalContext.current
    DisposableEffect(owner) {
        val view = runCatching { youtubeView(context, id, start) {
            broken = true
            fail("Pemutar video berhenti. Coba lagi atau buka YouTube.")
        } }.getOrNull()
        web = view
        attach(view)
        if (view == null) fail("Pemutar video tidak tersedia. Coba perbarui Android System WebView.")
        val observer = LifecycleEventObserver { _, event ->
            if (view != null && !broken) {
                when (event) {
                    Lifecycle.Event.ON_PAUSE -> {
                        view.evaluateJavascript("if(window.ready){player.pauseVideo()}", null)
                        view.onPause()
                    }
                    Lifecycle.Event.ON_RESUME -> view.onResume()
                    else -> Unit
                }
            }
        }
        owner.lifecycle.addObserver(observer)
        onDispose {
            owner.lifecycle.removeObserver(observer)
            broken = true
            attach(null)
            if (view != null) {
                (view.parent as? android.view.ViewGroup)?.removeView(view)
                view.destroy()
            }
        }
    }
    val view = web ?: return
    AndroidView(factory = { view }, modifier = modifier)
    LaunchedEffect(view, owner) {
        owner.lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            var ready = false
            var polls = 0
            while (!broken) {
                view.evaluateJavascript("window.snapshot?snapshot():null") { raw ->
                    if (!broken) VideoState.parse(raw)?.let {
                        ready = true
                        if (it.error == 0) update(it)
                        else fail("Video tidak dapat diputar di sini (${it.error}). Coba buka di YouTube.")
                    }
                }
                delay(if (ready) 600 else 250)
                if (!ready && ++polls >= 60) {
                    fail("Video terlalu lama dimuat. Periksa koneksi atau buka YouTube.")
                    break
                }
            }
        }
    }
}
