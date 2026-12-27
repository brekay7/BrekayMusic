package id.brekay.music

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.unit.dp

private enum class TvTab(val title: String) {
    HOME("Beranda"), SEARCH("Cari"), PODCAST("Podcast"), LIBRARY("Koleksi"), HISTORY("Riwayat"), SETTINGS("Pengaturan")
}

@Composable
internal fun TvScreen(library: Library, playback: Playback, search: SongSearch, day: Long,
    ranked: List<Song>, ranking: Ranking?, daily: List<Mix>, hits: List<Mix>, catalog: List<Mix>) {
    var tab by rememberSaveable { mutableStateOf(TvTab.HOME) }
    var category by rememberSaveable { mutableStateOf("Playlist") }
    var saved by remember { mutableStateOf<SavedPlaylist?>(null) }
    var web by remember { mutableStateOf<Playlist?>(null) }
    val webTracks = remember(web) { mutableStateOf(emptyList<Song>()) }
    var eq by rememberSaveable { mutableStateOf(false) }
    var expanded by rememberSaveable { mutableStateOf(false) }
    var artist by remember { mutableStateOf<Song?>(null) }
    var options by remember { mutableStateOf<Song?>(null) }
    val player = playback.song != null && expanded
    val actions = remember(library, playback) { SongActions(library, playback) { options = it } }
    val openMix: (Mix) -> Unit = { saved = it.playlist(day) }
    val navigate: (TvTab) -> Unit = {
        if (it == TvTab.HOME) {
            if (tab == it && saved == null && web == null) search.feed.refreshRecommendations()
            else search.feed.refreshIfStale()
        }
        saved = null
        web = null
        eq = false
        tab = it
    }
    val back: () -> Unit = {
        when {
            artist != null -> artist = null
            player -> expanded = false
            web != null -> web = null
            saved != null -> saved = null
            eq -> eq = false
            else -> navigate(TvTab.HOME)
        }
    }
    val input = LocalInputModeManager.current
    DisposableEffect(playback) {
        input.requestInputMode(InputMode.Keyboard)
        playback.onPlayRequested = { expanded = true }
        onDispose { playback.onPlayRequested = null }
    }
    BackHandler(player || saved != null || web != null || tab != TvTab.HOME, onBack = back)
    PlaybackClock(playback, player)
    val holder = rememberSaveableStateHolder()
    val detailHolder = key(saved?.id, web?.id) { rememberSaveableStateHolder() }
    val detailMemory = remember(saved?.id, web?.id) { TvFocusMemory() }
    val route = when {
        artist != null -> "artist"
        player -> "player"
        web != null -> "public"
        saved != null -> "detail"
        eq -> "eq"
        else -> tab.name
    }
    val focus = remember { FocusRequester() }
    val memories = remember { mutableMapOf<TvTab, TvFocusMemory>() }
    val memory = when (route) {
        tab.name -> memories.getOrPut(tab) { TvFocusMemory() }
        "detail", "public" -> detailMemory
        else -> null
    }
    val navFocus = remember { FocusRequester() }
    val art = playback.song?.let { rememberPlayingArtwork(it, player) }
    CompositionLocalProvider(LocalTv provides true) {
        Box(Modifier.fillMaxSize()
            .onPreviewKeyEvent { playback.videoKey == null && playback.handleMediaKey(it.nativeKeyEvent) }
            .brekayBackground()) {
            if (artist != null) {
                Box(Modifier.fillMaxSize().focusRequester(focus)) {
                    ArtistPage(requireNotNull(artist), search.source, actions, { artist = null }) { songs, i ->
                        playback.play(songs, i)
                        artist = null
                    }
                }
            } else if (player) {
                Box(Modifier.fillMaxSize().focusRequester(focus)) {
                    TvPlayer(actions, requireNotNull(art), back, { artist = it })
                }
            } else Column(Modifier.fillMaxSize().safeDrawingPadding().padding(horizontal = 34.dp, vertical = 14.dp)) {
                TvHeader(tab, navigate, playback, art, navFocus) { expanded = true }
                if (playback.failedToConnect) Label("Pemutar gagal terhubung. Buka ulang aplikasi.", 15, Bold, Accent)
                Box(Modifier.weight(1f).fillMaxWidth().focusRequester(focus), contentAlignment = Alignment.TopCenter) {
                    val panel: @Composable () -> Unit = {
                        when {
                            web != null -> PlaylistDetail(requireNotNull(web), search.source, actions, back, webTracks)
                            saved != null -> {
                                val initial = requireNotNull(saved)
                                val inLibrary = tab == TvTab.LIBRARY
                                val entry = when {
                                    inLibrary -> library.shelf.lists.firstOrNull { it.id == initial.id }
                                    initial.id == "mix:jawa" -> hits.firstOrNull { it.art == "jawa" }?.playlist(day)
                                    initial.isDaily -> daily.firstOrNull { "mix:${it.art}" == initial.id }?.playlist(day)
                                    else -> null
                                } ?: initial
                                TvPlaylist(library.visibleEntry(entry), actions, back, inLibrary) { navigate(TvTab.SEARCH) }
                            }
                            eq -> Box(Modifier.widthIn(max = 790.dp)) { EqualizerSettings(library, back) }
                            tab == TvTab.HOME -> TvHome(search, actions, ranked, ranking, daily, hits, navFocus, openMix)
                            tab == TvTab.SEARCH -> SearchScreen(search, actions, openMix, { web = it }, catalog)
                            tab == TvTab.PODCAST -> PodcastShelf(search.source, actions)
                            tab == TvTab.LIBRARY -> Column(Modifier.widthIn(max = 840.dp).fillMaxSize()) {
                                Choices(listOf("Playlist", "Disukai", "Offline"), category) { category = it }
                                when (category) {
                                    "Playlist" -> SavedCollection(library, { saved = it }) { navigate(TvTab.SEARCH) }
                                    "Offline" -> OfflineCollection(actions)
                                    else -> Collection(false, actions, { navigate(TvTab.SEARCH) }, back)
                                }
                            }
                            tab == TvTab.HISTORY -> Box(Modifier.widthIn(max = 840.dp)) {
                                Collection(true, actions, { navigate(TvTab.SEARCH) }, back)
                            }
                            else -> Box(Modifier.widthIn(max = 790.dp)) { Settings(library, back) { eq = true } }
                        }
                    }
                    val states = if (saved != null || web != null) detailHolder else holder
                    states.SaveableStateProvider(route) {
                        CompositionLocalProvider(LocalTvFocusMemory provides memory) { panel() }
                    }
                }
            }
            options?.let { SongSheet(it, actions) { options = null } }
        }
        LaunchedEffect(route) {
            // Lazy rows and constraint-based layouts attach their focus targets during measure.
            withFrameNanos { }
            if (route != "player" && memory?.restore() != true && !focus.requestFocus() && route != "artist") {
                navFocus.requestFocus()
            }
        }
    }
}

@Composable
private fun TvHeader(tab: TvTab, navigate: (TvTab) -> Unit, playback: Playback, art: PlayingArtwork?,
    navFocus: FocusRequester, expand: () -> Unit) {
    Row(Modifier.fillMaxWidth().height(62.dp).padding(bottom = 10.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Glyph(R.drawable.mark, size = 34, tint = Color.Unspecified)
        Spacer(Modifier.width(8.dp))
        Label("Brekay Music", 19, Heavy, spacing = -.8)
        Spacer(Modifier.width(18.dp))
        Row(Modifier.focusRequester(navFocus), horizontalArrangement = Arrangement.spacedBy(3.dp)) {
            for (target in TvTab.entries) {
                val active = target == tab
                Row(Modifier.height(40.dp).clip(CircleShape)
                    .then(if (active) Modifier.background(Neon) else Modifier)
                    .tvFocus(true).clickable { navigate(target) }.padding(horizontal = 12.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    if (target == TvTab.SETTINGS) Glyph(R.drawable.ic_settings, target.title, 21, if (active) Black else Grey)
                    else Label(target.title, 15, Bold, if (active) Black else Grey)
                }
            }
        }
        val song = playback.song
        if (song != null && art != null) {
            Spacer(Modifier.weight(1f))
            Row(Modifier.widthIn(max = 196.dp).height(47.dp).clip(RoundedCornerShape(12.dp))
                .background(art.colors.mini).tvFocus().clickable(onClick = expand).padding(horizontal = 8.dp),
                verticalAlignment = Alignment.CenterVertically) {
                PlayingCover(song, art, Modifier.size(32.dp).clip(RoundedCornerShape(6.dp)), false)
                Spacer(Modifier.width(10.dp))
                Label(song.title, 14, Bold, modifier = Modifier.weight(1f, false))
                Spacer(Modifier.width(10.dp))
                Glyph(if (playback.playing) R.drawable.ic_equalizer else R.drawable.ic_play_arrow,
                    "Buka pemutar", 21, Accent)
            }
        }
    }
}

@Composable
private fun TvHome(search: SongSearch, actions: SongActions, ranked: List<Song>, ranking: Ranking?,
    daily: List<Mix>, hits: List<Mix>, navFocus: FocusRequester, open: (Mix) -> Unit) {
    var mood by rememberSaveable { mutableStateOf("Semua") }
    val feed = search.feed
    val selected = remember(mood, feed.round, ranked, actions.library.available.until) { feed.order(mood, ranked).map(actions.library::filtered).filter { it.songs.isNotEmpty() }.ifEmpty { mixes } }
    val picks = rememberPicks(search, actions.library, mood, selected, ranked, ranking?.tracks.orEmpty())
    val playback = actions.playback
    val recent = actions.library.recent
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val width = (maxWidth - 70.dp) / 6
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 26.dp)) {
            item {
                Row(Modifier.fillMaxWidth().height(182.dp), horizontalArrangement = Arrangement.spacedBy(24.dp)) {
                    Box(Modifier.weight(1.6f).fillMaxHeight().clip(RoundedCornerShape(22.dp))
                        .border(1.dp, White.copy(.14f), RoundedCornerShape(22.dp))) {
                        HeroArt("dance")
                        Column(Modifier.padding(horizontal = 24.dp).fillMaxHeight().fillMaxWidth(.82f),
                            verticalArrangement = Arrangement.Center) {
                            HeroBadge()
                            Label(picks.mix.name, 36, Heavy, spacing = -1.6)
                            Label(picks.mix.artists, 14, Bold, White.copy(.84f))
                            Spacer(Modifier.height(16.dp))
                            Row(Modifier.focusProperties { up = navFocus }, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                PrimaryButton("Putar") { playback.play(picks.mix.songs) }
                                TvButton("Lihat mix") { open(picks.mix) }
                            }
                        }
                    }
                    Column(Modifier.weight(1f).background(White.copy(.042f), RoundedCornerShape(20.dp))
                        .padding(horizontal = 12.dp)) {
                        Row(Modifier.fillMaxWidth().height(38.dp).padding(start = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                            Label("Rekomendasi", 20, Heavy, modifier = Modifier.weight(1f))
                            Action(R.drawable.ic_refresh, "Segarkan rekomendasi", 20, Accent, feed::refreshRecommendations)
                        }
                        picks.songs.take(3).forEach { song ->
                            Row(Modifier.height(48.dp).fillMaxWidth().tvFocus().clickable { playback.playRadio(song) }
                                .padding(horizontal = 5.dp), verticalAlignment = Alignment.CenterVertically) {
                                SongCover(song, Modifier.size(39.dp).clip(RoundedCornerShape(7.dp)))
                                Spacer(Modifier.width(12.dp))
                                Column(Modifier.weight(1f)) {
                                    Label(song.title, 14, Heavy)
                                    Label(song.artist.artistName(), 12, color = Grey)
                                }
                                Glyph(R.drawable.ic_play_arrow, size = 20, tint = Grey)
                            }
                        }
                    }
                }
            }
            item {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    TvSection("Daily Mix")
                    Spacer(Modifier.width(12.dp))
                    Label("Diperbarui setiap hari", 13, color = Grey)
                }
                Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                    daily.forEach { entry -> TvTile(entry, Modifier.width(width)) { open(entry) } }
                }
            }
            item {
                TvSection("Lagi populer")
                Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                    hits.sortedByDescending { it.art == "jawa" }.forEach { entry ->
                        Box(Modifier.weight(1f).height(118.dp).clip(RoundedCornerShape(12.dp)).tvFocus()
                            .clickable { open(entry) }) {
                            Cover(entry.art, Modifier.matchParentSize())
                            Box(Modifier.matchParentSize().background(Brush.verticalGradient(listOf(
                                Color.Transparent, Color.Black.copy(.87f)))))
                            Label(entry.name, 19, Heavy, modifier = Modifier.align(Alignment.BottomStart).padding(14.dp))
                        }
                    }
                }
            }
            if (ranking != null && ranking.tracks.isNotEmpty()) item {
                TvSection("Trending Indonesia")
                Label(if (ranking.cached) "Apple Music · Terakhir tersimpan" else "Apple Music · Top ${ranking.tracks.size}",
                    13, color = Grey, modifier = Modifier.padding(bottom = 8.dp))
                TvSongStrip(ranking.tracks.take(12), width) { playback.play(ranking.tracks, it) }
                TvButton("Lihat tangga lagu") { open(Mix(IndonesiaChart.title, "chart:ID", ranking.tracks)) }
            }
            item {
                TvSection("Mix Brekay")
                Row(horizontalArrangement = Arrangement.spacedBy(9.dp)) {
                    moods.keys.forEach { name -> Pill(name, mood == name) { mood = name } }
                }
                Spacer(Modifier.height(12.dp))
                key(mood) {
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                        items(selected, key = { it.art }) { mix -> TvTile(mix, Modifier.width(width)) { open(mix) } }
                    }
                }
            }
            item {
                TvSection("Pilihan lainnya")
                val others = picks.songs.drop(3)
                TvSongStrip(others, width) { playback.playRadio(others[it]) }
            }
            if (recent.isNotEmpty()) item {
                TvSection("Dengarkan lagi")
                TvSongStrip(recent.take(12), width) { playback.playRadio(recent[it]) }
            }
        }
    }
}

@Composable
internal fun TvSection(title: String) {
    Label(title, 21, Heavy, modifier = Modifier.padding(top = 14.dp, bottom = 9.dp))
}

@Composable
internal fun TvTile(mix: Mix, modifier: Modifier, click: () -> Unit) {
    Column(modifier.clip(RoundedCornerShape(11.dp)).tvFocus().clickable(onClick = click)) {
        Box(Modifier.fillMaxWidth().aspectRatio(1f).clip(RoundedCornerShape(11.dp))) {
            Cover(mix.art, Modifier.matchParentSize())
            Box(Modifier.matchParentSize().background(Brush.verticalGradient(
                .36f to Color.Transparent, 1f to Color.Black.copy(.82f))))
            Box(Modifier.padding(10.dp)) { Glyph(R.drawable.mark, size = 16) }
            Label(mix.name, 16, Heavy, modifier = Modifier.align(Alignment.BottomStart).padding(9.dp), lines = 2)
        }
        Label(mix.category.ifBlank { mix.artists }, 13, Bold, Grey, Modifier.padding(4.dp, 6.dp), spacing = -.35)
    }
}

@Composable
private fun TvSongStrip(songs: List<Song>, width: androidx.compose.ui.unit.Dp, play: (Int) -> Unit) {
    LazyRow(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
        itemsIndexed(songs) { index, song ->
            Column(Modifier.width(width).tvFocus().clickable { play(index) }.padding(4.dp)) {
                SongCover(song, Modifier.fillMaxWidth().aspectRatio(1f).clip(RoundedCornerShape(10.dp)))
                Label(song.title, 14, Bold, modifier = Modifier.padding(top = 6.dp))
                Label(song.artist.artistName(), 13, color = Grey)
            }
        }
    }
}

@Composable
internal fun TvButton(text: String, icon: Int? = null, click: () -> Unit) {
    Row(Modifier.height(40.dp).clip(CircleShape).background(White.copy(.09f))
        .border(1.dp, White.copy(.14f), CircleShape).tvFocus(true)
        .clickable(onClick = click).padding(horizontal = 15.dp), verticalAlignment = Alignment.CenterVertically) {
        if (icon != null) {
            Glyph(icon, size = 20)
            Spacer(Modifier.width(7.dp))
        }
        Label(text, 14, Bold)
    }
}
