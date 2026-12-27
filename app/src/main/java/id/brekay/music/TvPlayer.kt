package id.brekay.music

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.key.*
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.media3.common.Player

private enum class Panel { PLAY, LYRICS, QUEUE, SIMILAR }

@Composable
internal fun TvPlayer(actions: SongActions, art: PlayingArtwork, back: () -> Unit, artist: (Song) -> Unit,
    loadVideo: ((Song) -> List<VideoVariant>)? = null,
    lookup: suspend (Song, Long) -> Lyrics? = LyricsCatalog::fetch) {
    val playback = actions.playback
    val library = actions.library
    val song = playback.song ?: return
    val palette = animatedCoverColors(art.colors)
    var panel by rememberSaveable { mutableStateOf(Panel.PLAY) }
    var adding by remember(song.key) { mutableStateOf(false) }
    val vinyl = rememberSaveable { mutableStateOf(false) }
    val video = rememberCoverVideo(song, playback, library, loadVideo)
    val full = video?.full == true
    if (adding) PlaylistPicker(song, library.shelf) { adding = false }
    val close = { panel = Panel.PLAY }
    BackHandler(!full && panel != Panel.PLAY, onBack = close)
    val focus = remember { FocusRequester() }
    CompositionLocalProvider(LocalPlayerColors provides palette) {
        BoxWithConstraints(Modifier.fillMaxSize().coverBackground(palette)
            .then(if (full) Modifier else Modifier.safeDrawingPadding().padding(horizontal = 44.dp, vertical = 22.dp))) {
            val input = androidx.compose.ui.platform.LocalInputModeManager.current
            LaunchedEffect(panel, video != null, full, song.key.takeIf { panel == Panel.LYRICS }) {
                if (full || video != null && panel == Panel.PLAY) return@LaunchedEffect
                input.requestInputMode(androidx.compose.ui.input.InputMode.Keyboard)
                withFrameNanos { }
                focus.requestFocus()
            }
            val details = panel != Panel.PLAY
            val side = when {
                full -> maxWidth
                video != null -> maxWidth * .53f
                else -> minOf(maxWidth * .395f, maxHeight - if (details) 168.dp else 78.dp, 404.dp)
                    .coerceAtLeast(155.dp)
            }
            Row(Modifier.fillMaxSize(), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(40.dp)) {
                Column(Modifier.width(side), horizontalAlignment = Alignment.CenterHorizontally) {
                    val bounds = if (full) Modifier.fillMaxSize() else Modifier.fillMaxWidth().aspectRatio(16f / 9f)
                    PlayerCover(song, playback, side, art, video, bounds, vinyl)
                    if (details && !full) {
                        Spacer(Modifier.height(12.dp))
                        Label(song.title, 19, Heavy)
                        Label(song.artist.artistName(), 14, Bold, Grey)
                        if (video == null) TvSeek(playback)
                        Row(verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                            Action(R.drawable.ic_skip_previous, "Sebelumnya", 31) { playback.skipFromPlayer(video, false) }
                            PlayToggle(playback, false, video = video)
                            Action(R.drawable.ic_skip_next, "Berikutnya", 31) { playback.skipFromPlayer(video, true) }
                        }
                    }
                }
                if (!full) Box(Modifier.weight(1f).fillMaxHeight()
                    .then(if (details) Modifier.focusRequester(focus) else Modifier),
                    contentAlignment = Alignment.CenterStart) {
                    when (panel) {
                        Panel.LYRICS -> key(song.key) { LyricsScreen(song, playback, library, lookup, close) }
                        Panel.QUEUE -> TvQueue(actions, close)
                        Panel.SIMILAR -> TvSimilar(song, actions, close)
                        Panel.PLAY -> Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState())) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Action(R.drawable.ic_arrow_back, "Tutup pemutar", 27) { video?.leave?.invoke(false); back() }
                                Label(if (song.podcast) "PODCAST" else "SEDANG DIPUTAR", 12, Heavy, palette.accent, Modifier.weight(1f), spacing = 1.8)
                                Action(R.drawable.ic_playlist_add, "Tambahkan ke playlist", 26) { adding = true }
                                LikeAction(song, library, palette.accent)
                            }
                            Spacer(Modifier.height(14.dp))
                            Label(song.title, 32, Heavy, lines = 2, spacing = -1.15)
                            val openArtist = { video?.pause?.invoke(); artist(song) }
                            if (song.podcast) ChannelLink(song, openArtist)
                            else ArtistLink(song, 18, { openArtist() }, palette.lyric)
                            if (video == null && playback.error) Label("Audio belum bisa dimuat. Pilih Coba lagi atau lagu lain.",
                                14, Bold, palette.accent, lines = 2)
                            Spacer(Modifier.height(16.dp))
                            if (video == null) TvSeek(playback)
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically) {
                                ModeAction(R.drawable.ic_shuffle, "Acak", 25, playback.shuffled, playback::shuffle)
                                Action(R.drawable.ic_skip_previous, "Sebelumnya", 38) { playback.skipFromPlayer(video, false) }
                                Box(Modifier.focusRequester(focus)) { PlayToggle(playback, true, video = video) }
                                Action(R.drawable.ic_skip_next, "Berikutnya", 38) { playback.skipFromPlayer(video, true) }
                                ModeAction(if (playback.repeat == Player.REPEAT_MODE_ONE) R.drawable.ic_repeat_one else R.drawable.ic_repeat,
                                    "Ulang", 25, playback.repeat != Player.REPEAT_MODE_OFF, playback::cycleRepeat)
                            }
                            Spacer(Modifier.height(22.dp))
                            FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                if (!song.podcast) TvButton("Lirik", R.drawable.ic_lyrics) {
                                    if (video != null) video.leave(video.session.requested && !video.session.error)
                                    panel = Panel.LYRICS
                                }
                                if (!song.isLocal) TvButton(if (video == null) "Video" else "Sampul",
                                    if (video == null) R.drawable.ic_video else R.drawable.ic_disc) {
                                    if (video == null) playback.showVideo() else video.leave(video.session.requested && !video.session.error)
                                }
                                TvButton("Antrean", R.drawable.ic_queue_music) { panel = Panel.QUEUE }
                                if (!song.podcast) TvButton("Lagu serupa") { panel = Panel.SIMILAR }
                            }
                            Row(Modifier.heightIn(min = 52.dp).fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                if (song.isLocal) Label(song.qualityLabel(), 13, Bold, palette.accent)
                                else Download(song, library, accent = palette.accent)
                                Spacer(Modifier.weight(1f))
                                Label(library.quality.label, 13, Bold, Grey)
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun TvSimilar(song: Song, actions: SongActions, close: () -> Unit) {
    val playback = actions.playback
    var matches by remember(song.key) { mutableStateOf(relatedQueue(song, playback.queue, actions.library)) }
    LaunchedEffect(song.key) {
        val more = playback.similarSongs(song)
        if (more.isNotEmpty()) matches = relatedQueue(song, more + playback.queue, actions.library)
    }
    val tracks = matches.ifEmpty {
        remember(song.key) {
            personalMix(rankSongs(actions.library), emptyList(), song.key.hashCode().toLong())
                .songs.filterNot { it.key == song.key || it.identity() == song.identity() }.take(15)
        }
    }
    Column(Modifier.fillMaxSize()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Action(R.drawable.ic_arrow_back, "Tutup rekomendasi", click = close)
            Label(if (matches.isEmpty()) "Pilihan untukmu" else "Lagu serupa", 23, Heavy)
        }
        LazyColumn(Modifier.fillMaxSize()) {
            items(tracks, key = { it.key }) { track ->
                SongRow(track, false, { playback.playRadio(track); close() }) {
                    Action(R.drawable.ic_playlist_add, "Tambahkan ${track.title} ke antrean", 24, Accent) { playback.add(track) }
                    Action(R.drawable.ic_more_horiz, "Opsi ${track.title}", 24, Grey) { actions.options(track) }
                }
            }
        }
    }
}

@Composable
private fun TvSeek(playback: Playback) {
    val accent = LocalPlayerColors.current.accent
    val position = playback.position
    val length = playback.duration
    Column(Modifier.fillMaxWidth().tvFocus().onPreviewKeyEvent { event ->
        val delta = when (event.key) {
            Key.DirectionLeft -> -10_000L
            Key.DirectionRight -> 10_000L
            else -> return@onPreviewKeyEvent false
        }
        if (event.type == KeyEventType.KeyDown) playback.seek(playback.position + delta)
        true
    }.semantics { contentDescription = "Posisi putar, kiri atau kanan 10 detik" }
        .clickable(onClick = playback::toggle).padding(horizontal = 10.dp, vertical = 10.dp)) {
        Box(Modifier.fillMaxWidth().height(5.dp).clip(CircleShape).background(White.copy(.2f))) {
            Box(Modifier.fillMaxWidth((position.toFloat() / length.coerceAtLeast(1L)).coerceIn(0f, 1f))
                .fillMaxHeight().background(accent))
        }
        Row(Modifier.padding(top = 5.dp).fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Label(clock(position), 13, Bold, Grey)
            Label("←  10 detik  →", 12, Bold, Grey)
            Label(if (length > 0) clock(length) else "–:––", 13, Bold, Grey)
        }
    }
}
