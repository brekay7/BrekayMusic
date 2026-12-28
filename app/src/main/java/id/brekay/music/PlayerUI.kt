@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)

package id.brekay.music

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.media3.common.Player
import java.util.Locale

internal fun clock(ms: Long): String {
    val secs = ms / 1000
    return String.format(Locale.ROOT, "%d:%02d", secs / 60, secs % 60)
}

@Composable
internal fun PlayToggle(playback: Playback, large: Boolean, palette: CoverColors = LocalPlayerColors.current,
    video: CoverVideo? = null) {
    val error = video?.session?.let { it.error && !it.followingAudio } ?: playback.error
    val playing = video?.session?.requested ?: playback.playing
    val icon = when {
        error -> R.drawable.ic_refresh
        playing -> R.drawable.ic_pause
        else -> R.drawable.ic_play_arrow
    }
    val text = if (error) "Coba lagi" else if (playing) "Jeda" else "Lanjutkan"
    GlowButton(Modifier.size(if (large) 70.dp else 48.dp).clip(CircleShape)
        .then(if (large) Modifier.background(palette.controls) else Modifier), { if (video == null) playback.toggle() else video.toggle() }) {
        Glyph(icon, text, if (large) 44 else 32, if (large) Black else White)
        if (video == null && playback.loading) CircularProgressIndicator(
            Modifier.fillMaxSize().padding(5.dp), color = if (large) Black else palette.accent, strokeWidth = 2.dp)
    }
}

@Composable
internal fun MiniPlayer(song: Song, playback: Playback, library: Library, expand: () -> Unit, queue: () -> Unit,
    art: PlayingArtwork) {
    val palette = animatedCoverColors(art.colors)
    Box(Modifier.padding(horizontal = 10.dp).fillMaxWidth().clip(RoundedCornerShape(12.dp))
        .background(palette.mini).swipeAcross { playback.skip(it, restart = false) }
        .tvFocus().clickable(onClick = expand)) {
        Row(Modifier.fillMaxWidth().padding(start = 8.dp, top = 8.dp, bottom = 9.dp, end = 4.dp),
            verticalAlignment = Alignment.CenterVertically) {
            PlayingCover(song, art, Modifier.size(44.dp).clip(RoundedCornerShape(6.dp)), false)
            Spacer(Modifier.width(11.dp))
            if (playback.error) {
                Column(Modifier.weight(1f)) {
                    Label(song.title, 14, Bold)
                    Label("Gagal memutar • Coba lagi", 12, color = palette.accent)
                }
            } else SongTitle(song, Modifier.weight(1f))
            if (playback.error) Action(R.drawable.ic_skip_next, "Berikutnya", click = { playback.skip(true) })
            else LikeAction(song, library, palette.accent)
            PlayToggle(playback, false, palette)
            Action(R.drawable.ic_queue_music, "Antrean", click = queue)
        }
        Box(Modifier.align(Alignment.BottomStart).fillMaxWidth().height(2.dp).background(White.copy(.15f))) {
            androidx.compose.foundation.Canvas(Modifier.fillMaxSize()) {
                val fraction = (playback.position.toFloat() / playback.duration.coerceAtLeast(1L)).coerceIn(0f, 1f)
                drawRect(palette.controls, size = size.copy(width = size.width * fraction))
            }
        }
    }
}

@Composable
internal fun FullPlayer(playback: Playback, library: Library, collapse: () -> Unit, queue: () -> Unit,
    onArtist: (Song) -> Unit = {},
    artwork: PlayingArtwork? = null,
    loadVideo: ((Song) -> List<VideoVariant>)? = null,
    lookup: suspend (Song, Long) -> Lyrics? = LyricsCatalog::fetch) {
    val song = playback.song ?: return
    var lyricsOpen by rememberSaveable { mutableStateOf(false) }
    val vinyl = rememberSaveable { mutableStateOf(false) }
    val art = artwork ?: rememberPlayingArtwork(song, true)
    val palette = animatedCoverColors(art.colors)
    CompositionLocalProvider(LocalPlayerColors provides palette) {
        val video = rememberCoverVideo(song, playback, library, loadVideo)
        Box(Modifier.fillMaxSize().coverBackground(palette)
            .then(if (video?.full == true) Modifier else Modifier.safeDrawingPadding())) {
            if (lyricsOpen && video == null) {
                key(song.key) { LyricsScreen(song, playback, library, lookup) { lyricsOpen = false } }
            } else {
                PlayerControls(song, playback, library, art, video, vinyl, collapse, queue, onArtist) {
                    if (video != null) video.leave(video.resumeAudio)
                    lyricsOpen = true
                }
            }
        }
    }
}

@Composable
private fun PlayerControls(song: Song, playback: Playback, library: Library, art: PlayingArtwork,
    video: CoverVideo?, vinyl: MutableState<Boolean>, collapse: () -> Unit, queue: () -> Unit,
    onArtist: (Song) -> Unit, showLyrics: () -> Unit) {
    val palette = LocalPlayerColors.current
    var adding by remember(song.key) { mutableStateOf(false) }
    if (adding && !LocalPip.current) PlaylistPicker(song, library.shelf) { adding = false }
    BoxWithConstraints(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        val compact = maxHeight < 720.dp
        val edge = minOf(maxWidth - 56.dp, maxHeight * .47f, 420.dp)
        val scroll = key(song.key, video != null) { rememberLazyListState() }
        val full = video?.full == true
        val videoHeight = minOf((minOf(maxWidth, 512.dp) - 24.dp) * 9 / 16, maxHeight * .57f)
        // Local matches are ready for the first frame of a swipe. Only visible rows resolve covers.
        var matches by remember(song.key) { mutableStateOf(if (song.podcast) emptyList() else relatedQueue(song, playback.queue, library)) }
        val fallback = matches.isEmpty()
        val suggestions = if (song.podcast || !fallback) matches else remember(song.key) {
            personalMix(rankSongs(library), emptyList(), song.key.hashCode().toLong())
                .songs.filterNot { it.key == song.key || it.identity() == song.identity() }.take(15)
        }
        val scrolled by remember(scroll) { derivedStateOf { scroll.canScrollBackward } }
        var requested by remember(song.key) { mutableStateOf(false) }
        if (!song.podcast && (scrolled || requested)) LaunchedEffect(song.key) {
            requested = true
            val found = playback.similarSongs(song)
            if (found.isNotEmpty()) {
                val updated = relatedQueue(song, found + playback.queue, library)
                if (updated.isNotEmpty()) matches = updated
            }
        }
        val header: @Composable () -> Unit = {
            Row(Modifier.fillMaxWidth().heightIn(min = if (compact) 56.dp else 70.dp),
                verticalAlignment = Alignment.CenterVertically) {
                Action(R.drawable.ic_expand_more, "Tutup pemutar", 32) {
                    video?.let { it.leave(it.resumeAudio) }
                    collapse()
                }
                Label(if (song.podcast) "PODCAST" else "SEDANG DIPUTAR", 11, Bold,
                    modifier = Modifier.weight(1f), center = true, spacing = 1.5)
                Action(R.drawable.ic_queue_music, "Antrean", 28, click = queue)
            }
        }
        Column(Modifier.then(if (full) Modifier else Modifier.widthIn(max = 512.dp)).fillMaxSize(),
            horizontalAlignment = Alignment.CenterHorizontally) {
            // Keep the video surface attached while the queue or recommendations scroll below it.
            if (video != null) {
                if (!full) Box(Modifier.padding(horizontal = 12.dp)) { header() }
                val bounds = if (full) Modifier.fillMaxSize() else Modifier.padding(horizontal = 12.dp)
                    .fillMaxWidth().height(videoHeight)
                PlayerCover(song, playback, edge, art, video, bounds, vinyl)
            }
            if (!full) LazyColumn(Modifier.fillMaxWidth().weight(1f), state = scroll,
                contentPadding = PaddingValues(bottom = 24.dp)) {
                item {
                    Column(Modifier.fillMaxWidth().padding(horizontal = 12.dp),
                        horizontalAlignment = Alignment.CenterHorizontally) {
                        if (video == null) {
                            header()
                            Spacer(Modifier.height(if (compact) 6.dp else 18.dp))
                            PlayerCover(song, playback, edge.coerceAtLeast(185.dp), art, null, Modifier, vinyl)
                        }
                        Spacer(Modifier.height(if (compact) 14.dp else 29.dp))
                        Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                            if (song.podcast) {
                                Column(Modifier.weight(1f)) {
                                    Label(song.title, 20, Heavy, lines = 3)
                                    ChannelLink(song) { video?.pause?.invoke(); onArtist(song) }
                                }
                            } else SongTitle(song, Modifier.weight(1f), large = true, onArtist = {
                                video?.pause?.invoke()
                                onArtist(it)
                            })
                            Action(R.drawable.ic_playlist_add, "Tambahkan ke playlist", 25, White) { adding = true }
                            LikeAction(song, library, palette.accent)
                        }
                        Column(Modifier.padding(horizontal = 10.dp)) {
                            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                if (!song.podcast) Row(Modifier.clip(CircleShape).background(palette.controls)
                                    .tvFocus().clickable(onClick = showLyrics).padding(horizontal = 15.dp, vertical = 7.dp),
                                    verticalAlignment = Alignment.CenterVertically) {
                                    Glyph(R.drawable.ic_lyrics, size = 17, tint = Black)
                                    Spacer(Modifier.width(7.dp))
                                    Label("Lirik", 14, Heavy, Black)
                                }
                                if (!song.isLocal) {
                                    Spacer(Modifier.width(8.dp))
                                    Row(Modifier.clip(CircleShape).background(White.copy(.12f)).clickable {
                                        if (video == null) playback.showVideo() else video.leave(video.resumeAudio)
                                    }
                                        .padding(horizontal = 12.dp, vertical = 7.dp), verticalAlignment = Alignment.CenterVertically) {
                                        Glyph(if (video == null) R.drawable.ic_video else R.drawable.ic_disc, size = 17)
                                        Spacer(Modifier.width(6.dp))
                                        Label(if (video == null) "Video" else "Sampul", 14, Heavy)
                                    }
                                }
                                Spacer(Modifier.weight(1f))
                                if (song.isLocal) Label(song.qualityLabel(), 12, Bold, Grey)
                                else Download(song, library, accent = palette.accent)
                            }
                            if (video == null && playback.error) {
                                Label(if (song.isLocal) "File lokal tidak dapat dibuka. Periksa akses ke file."
                                else "Gagal memuat audio. Coba lagi atau pilih rekaman lain di Cari.",
                                    13, color = palette.accent, lines = 3, modifier = Modifier.padding(8.dp))
                            }
                            if (video == null) SeekBar(playback, palette.accent)
                            Spacer(Modifier.height(if (compact) 5.dp else 12.dp))
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically) {
                                ModeAction(R.drawable.ic_shuffle, "Acak", 24, playback.shuffled, playback::shuffle)
                                Action(R.drawable.ic_skip_previous, "Sebelumnya", 37) { playback.skipFromPlayer(video, false) }
                                PlayToggle(playback, true, video = video)
                                Action(R.drawable.ic_skip_next, "Berikutnya", 37) { playback.skipFromPlayer(video, true) }
                                ModeAction(if (playback.repeat == Player.REPEAT_MODE_ONE) R.drawable.ic_repeat_one else R.drawable.ic_repeat,
                                    "Ulang", 24, playback.repeat != Player.REPEAT_MODE_OFF, playback::cycleRepeat)
                            }
                        }
                        Spacer(Modifier.height(28.dp))
                        Row(Modifier.padding(horizontal = 16.dp).fillMaxWidth().clip(RoundedCornerShape(14.dp))
                            .background(White.copy(.065f)).tvFocus().clickable(onClick = queue).padding(14.dp),
                            verticalAlignment = Alignment.CenterVertically) {
                            Glyph(R.drawable.ic_queue_music, tint = Grey)
                            Spacer(Modifier.width(12.dp))
                            Label("Antrean", 14, Bold, modifier = Modifier.weight(1f))
                            Label("${playback.queue.size} " + if (song.podcast) "episode" else "lagu", 13, color = Grey)
                            Glyph(R.drawable.ic_chevron_right, tint = Grey)
                        }
                    }
                }
                if (song.podcast) {
                    val next = playback.queue.drop(playback.index + 1)
                    if (next.isNotEmpty()) item { Heading("Berikutnya") }
                    itemsIndexed(next) { i, episode ->
                        SongRow(episode, false, {
                            if (video == null) playback.go(playback.index + i + 1)
                            else playback.watch(playback.queue, playback.index + i + 1)
                        }) {
                            Action(R.drawable.ic_video, "Tonton ${episode.title}") {
                                playback.watch(playback.queue, playback.index + i + 1)
                            }
                        }
                    }
                    return@LazyColumn
                }
                item {
                    Spacer(Modifier.height(22.dp))
                    Heading(if (fallback) "Pilihan untukmu" else "Lagu serupa")
                    Label(if (fallback) "Dari Mix Brekay" else "Berdasarkan ${song.title}", 13, color = Grey,
                        modifier = Modifier.padding(start = inset, end = inset, bottom = 12.dp))
                }
                itemsIndexed(suggestions, key = { _, track -> track.key }) { _, track ->
                    SongRow(track, false, { playback.playRadio(track) }) {
                        Action(R.drawable.ic_playlist_add, "Tambahkan ${track.title} ke antrean", 24, palette.accent) {
                            playback.add(track)
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun SeekBar(playback: Playback, accent: Color = Accent, timeColor: Color = Grey) {
    var drag by remember(playback.index, playback.song) { mutableStateOf<Float?>(null) }
    val length = playback.duration
    val current = drag?.toLong() ?: playback.position
    Slider(value = current.toFloat().coerceIn(0f, length.coerceAtLeast(1).toFloat()),
        onValueChange = { drag = it }, enabled = length > 0,
        valueRange = 0f..length.coerceAtLeast(1).toFloat(),
        onValueChangeFinished = { drag?.let { playback.seek(it.toLong()) }; drag = null },
        modifier = Modifier.semantics { contentDescription = "Posisi putar" },
        colors = SliderDefaults.colors(thumbColor = accent, activeTrackColor = accent, inactiveTrackColor = Surface),
        thumb = { Box(Modifier.size(13.dp).clip(CircleShape).background(accent)) },
        track = { state ->
            Box(Modifier.fillMaxWidth().height(4.dp).clip(CircleShape).background(White.copy(.23f))) {
                Box(Modifier.fillMaxWidth(state.value / state.valueRange.endInclusive)
                    .fillMaxHeight().background(accent))
            }
        })
    Row(Modifier.fillMaxWidth().padding(horizontal = 6.dp), horizontalArrangement = Arrangement.SpaceBetween) {
        Label(clock(current), 12, color = timeColor)
        Label(if (length > 0) clock(length) else "–:––", 12, color = timeColor)
    }
}

@Composable
fun SongSheet(song: Song, actions: SongActions, close: () -> Unit) {
    var adding by remember(song.key) { mutableStateOf(false) }
    if (adding) {
        PlaylistPicker(song, actions.library.shelf, close)
        return
    }
    val liked = actions.library.liked(song)
    val resolver = androidx.compose.ui.platform.LocalContext.current.contentResolver
    BrekaySheet(close) {
        SongRow(song, false, { actions.playback.playRadio(song); close() }) {
            Box(Modifier.padding(end = 14.dp)) { Glyph(R.drawable.ic_play_arrow) }
        }
        HorizontalDivider(Modifier.padding(16.dp), color = White.copy(.12f))
        SheetItem(R.drawable.ic_playlist_add, if (actions.playback.queue.isEmpty()) "Putar lagu" else "Tambahkan ke antrean") {
            actions.playback.add(song)
            close()
        }
        SheetItem(R.drawable.ic_playlist_add, "Tambahkan ke playlist") { adding = true }
        SheetItem(if (liked) R.drawable.ic_favorite else R.drawable.ic_favorite_border,
            if (liked) "Hapus dari favorit" else "Simpan ke favorit") {
            actions.library.toggle(song)
            close()
        }
        if (!song.isLocal) Download(song,actions.library)
        if (song.isLocal) SheetItem(R.drawable.ic_delete_outline, "Lepas dari koleksi lokal") {
            actions.playback.forget(song)
            actions.library.forgetFile(song)
            releaseFile(resolver, song)
            close()
        }
        Spacer(Modifier.height(20.dp))
    }
}

@Composable
private fun SheetItem(icon: Int, title: String, click: () -> Unit) {
    Row(Modifier.fillMaxWidth().tvFocus().clickable(onClick = click).padding(horizontal = inset, vertical = 16.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Glyph(icon)
        Spacer(Modifier.width(14.dp))
        Label(title, 15, Bold)
    }
}
