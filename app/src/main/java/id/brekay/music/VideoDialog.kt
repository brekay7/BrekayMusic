package id.brekay.music

import android.content.Intent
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
    LaunchedEffect(playback.playing) { if (playback.playing) playback.toggle() }
    LaunchedEffect(song.key, attempt) {
        id = null
        video = null
        error = null
        id = withContext(Dispatchers.IO) {
            runCatching { resolve(song, app.source).videoId }.getOrNull()?.takeIf(youtubeId::matches)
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
    Dialog(onDismissRequest = { if (full) full = false else exit() },
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        val focus = remember { FocusRequester() }
        val problem = error
        val state = video
        val expanded = full && problem == null
        val colors = LocalPlayerColors.current
        BoxWithConstraints(Modifier.fillMaxSize().coverBackground(colors).safeDrawingPadding().onPreviewKeyEvent {
            val event = it.nativeKeyEvent
            val script = videoCommand(event.keyCode, state?.playing == true, expanded)
                ?: return@onPreviewKeyEvent false
            if (event.action == KeyEvent.ACTION_DOWN && event.repeatCount == 0) command(script)
            true
        }) {
            val landscape = maxWidth > maxHeight
            val compact = maxHeight < 364.dp
            Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally) {
                if (!expanded && (!compact || problem != null)) Row(Modifier.fillMaxWidth().padding(horizontal = if (tv) 28.dp else 8.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    Action(R.drawable.ic_arrow_back, "Tutup video", click = exit)
                    Label(if (landscape || problem != null) song.title else "VIDEO", 15, Heavy, modifier = Modifier.weight(1f))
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
                        Label(song.artist, 14, Bold, Grey, Modifier.padding(horizontal = 14.dp))
                        Spacer(Modifier.height(10.dp))
                    }
                    Row(Modifier.widthIn(max = 580.dp).fillMaxWidth().padding(horizontal = 8.dp),
                        horizontalArrangement = Arrangement.SpaceEvenly, verticalAlignment = Alignment.CenterVertically) {
                        if (compact) Action(R.drawable.ic_arrow_back, "Tutup video", click = exit)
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
                        if (compact) TvButton("Perbesar") { full = true }
                    }
                    if (!compact) Row(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.Center) {
                        Label(state?.speed ?: "…", 14, Heavy, colors.accent)
                        Spacer(Modifier.width(16.dp))
                        Label((state?.quality ?: "Kualitas") + " di ⚙ video", 12, Bold, Grey)
                        Spacer(Modifier.width(16.dp))
                        TvButton("Perbesar") { full = true }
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
