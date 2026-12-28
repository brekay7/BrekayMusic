package id.brekay.music

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle

private enum class Page { HOME, SEARCH, PODCAST, LIBRARY, ALL, HISTORY, SETTINGS, EQ }

@Composable
internal fun PlaybackClock(playback: Playback, showPlayer: Boolean) {
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(lifecycle, playback.playing, showPlayer) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            while (playback.playing) {
                playback.tick()
                delay(if (showPlayer) 200 else 1200)
            }
        }
    }
}

@Composable
fun BrekayScreen(library: Library, playback: Playback, search: SongSearch, television: Boolean = false) {
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val blocked = library.available.until
    val day by produceState(java.time.LocalDate.now().toEpochDay(), lifecycle) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            while (true) {
                value = java.time.LocalDate.now().toEpochDay()
                delay(60_000)
            }
        }
    }
    val ranked = remember(library.favorites, library.recent, library.plays, library.shelf.lists) {
        val savedTracks = library.shelf.lists.asSequence().filter { it.editable }.flatMap { it.songs }.take(40).toList()
        (rankSongs(library) + savedTracks).filterNot { it.podcast }.distinctBy { it.identity() }
    }
    val chart = rememberIndonesiaChart(search, library.dataSaver)
    val ranking = remember(chart, blocked, day) { chart?.copy(tracks = chart.tracks.filter(library.available::allowed)) }
    // Keep the order stable during the day, even when favorites or history change.
    val daily = remember(library, day, blocked) { dailyForDate(day, ranked, library.shelf.lists).map(library::filtered) }
    LaunchedEffect(library, day) { library.shelf.refreshDaily(day, daily) }
    val jawa = rememberJawa(search.source, library.dataSaver, day)
    val hits = remember(day, ranking, jawa, blocked) { (hitMixes(ranking?.tracks.orEmpty(), day) + jawa).map(library::filtered) }
    val catalog = remember(daily, hits, blocked) { daily + hits + mixes.map(library::filtered) }
    MaterialTheme(colorScheme = darkColorScheme(primary = Accent, background = Black, surface = Surface,
        onPrimary = Black, onSurface = White, onSurfaceVariant = Grey, surfaceVariant = Surface,
        surfaceContainer = Surface, surfaceContainerHigh = Color(0xFF2B1C39),
        surfaceContainerHighest = Color(0xFF3A264D), surfaceTint = Color.Transparent)) {
        if (television) {
            BoxWithConstraints(Modifier.fillMaxSize()) {
                // Some TV boxes report a phone density even on 4K screens.
                val scale = androidx.compose.ui.platform.LocalDensity.current.fontScale
                val viewport = androidx.compose.ui.unit.Density(constraints.maxWidth / 960f, scale)
                CompositionLocalProvider(androidx.compose.ui.platform.LocalDensity provides viewport) {
                    TvScreen(library, playback, search, day, ranked, ranking, daily, hits, catalog)
                }
            }
        } else {
            PhoneScreen(library, playback, search, day, ranked, ranking, daily, hits, catalog)
        }
    }
}

@Composable
private fun PhoneScreen(library: Library, playback: Playback, search: SongSearch, day: Long,
    ranked: List<Song>, ranking: Ranking?, daily: List<Mix>, hits: List<Mix>, catalog: List<Mix>) {
    var saved by remember { mutableStateOf<SavedPlaylist?>(null) }
    var playlist by remember { mutableStateOf<Playlist?>(null) }
    var tab by rememberSaveable { mutableStateOf("Disukai") }
    val openList: (Playlist) -> Unit = { playlist = it }
    var page by rememberSaveable { mutableStateOf(Page.HOME) }
    var mood by rememberSaveable { mutableStateOf("Semua") }
    var detail by rememberSaveable { mutableStateOf<String?>(null) }
    // Snapshot the mix when opened so playback never reorders the visible list.
    var personal by remember { mutableStateOf<Mix?>(null) }
    val mix = personal?.let { opened ->
        if (opened.art == "jawa") hits.firstOrNull { it.art == opened.art } ?: opened
        else daily.find { it.art == opened.art } ?: opened
    }
        ?: catalog.find { it.art == detail }
    var expanded by rememberSaveable { mutableStateOf(false) }
    DisposableEffect(playback) {
        playback.onPlayRequested = { if (playback.videoKey != null) expanded = true }
        onDispose { playback.onPlayRequested = null }
    }
    var queueOpen by rememberSaveable { mutableStateOf(false) }
    var options by remember { mutableStateOf<Song?>(null) }
    var artistTrack by rememberSaveable { mutableStateOf<String?>(null) }
    val openArtist: (Song) -> Unit = { artistTrack = it.encode() }
    val homeScroll = rememberLazyListState()
    val home = { page = Page.HOME }
    val showPlayer = expanded && playback.song != null
    val back = {
        when {
            showPlayer -> expanded = false
            saved != null -> saved = null
            playlist != null -> playlist = null
            personal != null -> personal = null
            detail != null -> detail = null
            page == Page.EQ -> page = Page.SETTINGS
            else -> page = Page.HOME
        }
    }
    BackHandler(showPlayer || saved != null || playlist != null || mix != null || page != Page.HOME, onBack = back)
    PlaybackClock(playback, showPlayer)
    val openMix: (Mix) -> Unit = {
        if (it.category.isNotEmpty()) personal = it else detail = it.art
    }
    val songActions = remember(library, playback) { SongActions(library, playback) { options = it } }
    val navigate: (Page) -> Unit = { target ->
        if (target == Page.HOME) {
            if (page == Page.HOME && mix == null) search.feed.refreshRecommendations() else search.feed.refreshIfStale()
        }
        page = target
        personal = null
        detail = null
        playlist = null
        saved = null
    }
    val tabs = listOf(Page.HOME, Page.SEARCH, Page.PODCAST, Page.LIBRARY)
    Box(Modifier.fillMaxSize().brekayBackground(), contentAlignment = Alignment.TopCenter) {
        val playingArt = playback.song?.let { rememberPlayingArtwork(it, showPlayer) }
        val behind = if (artistTrack != null) Modifier.clearAndSetSemantics {} else Modifier
        Column(behind.safeDrawingPadding().widthIn(max = 680.dp).fillMaxSize()) {
            if (playback.failedToConnect) {
                Label("Pemutar gagal terhubung. Buka ulang Brekay Music.", 14,
                    color = Accent, modifier = Modifier.padding(inset), lines = 2)
            }
            val canSwipe = page in tabs && playlist == null && mix == null && saved == null && !showPlayer
            val entry = remember(page, playlist, mix, saved) { androidx.compose.animation.core.Animatable(0f) }
            LaunchedEffect(entry) { entry.animateTo(1f, androidx.compose.animation.core.tween(260)) }
            Box(Modifier.fillMaxWidth().weight(1f).graphicsLayer {
                alpha = entry.value
                translationY = 12.dp.toPx() * (1f - entry.value)
            }.swipeAcross(canSwipe) { next ->
                tabs.getOrNull(tabs.indexOf(page) + if (next) 1 else -1)?.let(navigate)
            }) {
                when {
                    saved != null -> {
                        val entry = library.shelf.lists.firstOrNull { it.id == saved?.id } ?: requireNotNull(saved)
                        LocalPlaylist(library.visibleEntry(entry), songActions, back, true) { navigate(Page.SEARCH) }
                    }
                    playlist != null -> PlaylistDetail(requireNotNull(playlist), search.source, songActions, back)
                    mix != null -> LocalPlaylist(library.visibleEntry(remember(mix, day) { mix.playlist(day) }), songActions, back, false)
                    page == Page.HOME -> {
                        val feed = search.feed
                        val selected = remember(mood, feed.round, ranked, library.available.until) { feed.order(mood, ranked).map(library::filtered).filter { it.songs.isNotEmpty() }.ifEmpty { mixes } }
                        val picks = rememberPicks(search, library, mood, selected, ranked, ranking?.tracks.orEmpty())
                        LazyColumn(state = homeScroll, contentPadding = PaddingValues(bottom = 16.dp)) {
                            item {
                                BrandBar({ page = Page.HISTORY }, { page = Page.SETTINGS })
                                LazyRow(contentPadding = PaddingValues(horizontal = inset),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    moods.keys.forEach { name ->
                                        item { Pill(name, name == mood) { mood = name } }
                                    }
                                }
                                Spacer(Modifier.height(16.dp))
                                Hero(selected.first(), { openMix(selected.first()) }) {
                                    playback.play(selected.first().songs)
                                }
                            }
                            item {
                                Spacer(Modifier.height(14.dp))
                                PersonalCard(picks.mix, picks.starter, songActions) { personal = it }
                                if (mood == "Semua") {
                                    QuickMixes(hits, openMix)
                                }
                                Recommendations(picks.songs, playback, feed::refreshRecommendations)
                            }
                            if (mood == "Semua" && ranking != null) {
                                if (ranking.tracks.isNotEmpty()) {
                                    item(key = IndonesiaChart.key) { ChartRow(ranking, playback) { personal = it } }
                                } else if (!library.dataSaver) {
                                    item(key = IndonesiaChart.key) {
                                        Row(Modifier.padding(horizontal = inset), verticalAlignment = Alignment.CenterVertically) {
                                            Label("${IndonesiaChart.title} belum tersedia", 14, Bold, Grey, Modifier.weight(1f), lines = 2)
                                            Action(R.drawable.ic_refresh, "Muat ulang ${IndonesiaChart.title}", 20, Accent, feed::refresh)
                                        }
                                    }
                                }
                            }
                            item {
                                Heading("Mix Brekay") { page = Page.ALL }
                                if (mood == "Semua") {
                                    Label("Enam Daily Mix baru setiap hari", 13, color = Grey,
                                        modifier = Modifier.padding(start = inset, bottom = 12.dp))
                                    MixRow(daily, openMix)
                                }
                            }
                            if (mood == "Semua") {
                                item {
                                    Spacer(Modifier.height(12.dp))
                                    Heading("Lagi populer")
                                    MixRow(hits, openMix)
                                }
                                item {
                                    Spacer(Modifier.height(12.dp))
                                    Heading("Sesuai suasana")
                                }
                            }
                            item { key(mood, feed.round) { MixRow(selected.drop(1), openMix) } }
                            if (library.recent.isNotEmpty()) {
                                item {
                                    Spacer(Modifier.height(10.dp))
                                    Heading("Dengarkan lagi") { page = Page.HISTORY }
                                }
                                songRows(library.recent.take(3), songActions)
                            }
                            item {
                                Spacer(Modifier.height(10.dp))
                                Heading("Putar cepat")
                            }
                            songRows(selected.map { it.songs[Math.floorMod(feed.round, it.songs.size)] }, songActions)
                        }
                    }
                    page == Page.SEARCH -> SearchScreen(search, songActions, openMix, openList, catalog)
                    page == Page.PODCAST -> PodcastShelf(search.source, songActions)
                    page == Page.LIBRARY -> Column {
                        PageTitle("Koleksi")
                        Choices(listOf("Disukai", "Playlist", "Offline"), tab) { tab = it }
                        when (tab) {
                            "Playlist" -> SavedCollection(library, { saved = it }) { page = Page.SEARCH }
                            "Offline" -> OfflineCollection(songActions)
                            else -> Collection(false, songActions, { page = Page.SEARCH }, home)
                        }
                    }
                    page == Page.HISTORY -> Collection(true, songActions, { page = Page.SEARCH }, home)
                    page == Page.SETTINGS -> Settings(library, home) { page = Page.EQ }
                    page == Page.EQ -> EqualizerSettings(library, back)
                    page == Page.ALL -> Column {
                        PageTitle("Semua mix", home)
                        MixGrid(catalog, openMix)
                    }
                }
            }
            playback.song?.let { track ->
                MiniPlayer(track, playback, library, { expanded = true }, { queueOpen = true },
                    requireNotNull(playingArt))
            }
            Navigation(page, navigate)
        }
        androidx.compose.animation.AnimatedVisibility(showPlayer, modifier = behind,
            enter = androidx.compose.animation.slideInVertically { it } + androidx.compose.animation.fadeIn(),
            exit = androidx.compose.animation.slideOutVertically { it } + androidx.compose.animation.fadeOut()) {
            FullPlayer(playback, library, { expanded = false }, { queueOpen = true }, openArtist, playingArt)
        }
        artistTrack?.let { encoded ->
            ArtistPage(remember(encoded) { Song.decode(encoded) }, search.source, songActions,
                close = { artistTrack = null }) { tracks, index ->
                playback.play(tracks, index)
                artistTrack = null
                expanded = true
            }
        }
        if (queueOpen && !LocalPip.current) QueueSheet(playback, library) { queueOpen = false }
        if (!LocalPip.current) options?.let { SongSheet(it, songActions) { options = null } }
    }
}

@Composable
private fun QuickMixes(hits: List<Mix>, open: (Mix) -> Unit) {
    val shortcuts = remember(hits) { hits.filter { it.art == "jawa" || it.art == "hotID" }.reversed() }
    Row(Modifier.fillMaxWidth().padding(horizontal = inset).padding(bottom = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        shortcuts.forEach { mix ->
            Row(Modifier.weight(1f).height(54.dp).clip(RoundedCornerShape(12.dp)).background(White.copy(.075f))
                .clickable { open(mix) }, verticalAlignment = Alignment.CenterVertically) {
                Cover(mix.art, Modifier.size(54.dp).clip(androidx.compose.ui.graphics.RectangleShape))
                Label(mix.name, 13, Heavy, modifier = Modifier.padding(horizontal = 9.dp), lines = 2)
            }
        }
    }
}

@Composable
private fun BrandBar(history: () -> Unit, settings: () -> Unit) {
    Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 14.dp).heightIn(min = 76.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Glyph(R.drawable.mark, size = 40, tint = Color.Unspecified)
        Spacer(Modifier.width(7.dp))
        Label("Brekay Music", 23, Heavy, modifier = Modifier.weight(1f), spacing = -1.05)
        HeaderAction(R.drawable.ic_history, "Riwayat", history)
        HeaderAction(R.drawable.ic_settings, "Pengaturan", settings)
    }
}

@Composable
private fun HeaderAction(icon: Int, title: String, action: () -> Unit) {
    Box(Modifier.size(48.dp), contentAlignment = Alignment.Center) {
        Box(Modifier.size(40.dp).background(White.copy(.06f), CircleShape)
            .border(1.dp, White.copy(.09f), CircleShape))
        Action(icon, title, size = 22, click = action)
    }
}

@Composable
private fun Navigation(page: Page, select: (Page) -> Unit) {
    Column(Modifier.fillMaxWidth().background(Black)) {
        Box(Modifier.fillMaxWidth().height(1.dp).background(White.copy(.08f)))
        Row(Modifier.fillMaxWidth().padding(horizontal = 6.dp)) {
            listOf(Triple(Page.HOME, "Beranda", R.drawable.ic_home),
                Triple(Page.SEARCH, "Cari", R.drawable.ic_search),
                Triple(Page.PODCAST, "Podcast", R.drawable.ic_podcast),
                Triple(Page.LIBRARY, "Koleksi", R.drawable.ic_library_music)).forEach { (target, title, icon) ->
                val active = page == target || (target == Page.HOME && page > Page.LIBRARY)
                val tint by androidx.compose.animation.animateColorAsState(if (active) Accent else Grey, label = "Tab")
                Column(Modifier.weight(1f).semantics { selected = active }
                    .clickable(role = androidx.compose.ui.semantics.Role.Tab) { select(target) }
                    .background(Brush.verticalGradient(listOf(
                        tint.copy(if (active) .11f else 0f), Color.Transparent)))
                    .padding(bottom = 9.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    Box(Modifier.width(38.dp).height(3.dp).clip(CircleShape)
                        .then(if (active) Modifier.background(Neon) else Modifier))
                    Spacer(Modifier.height(9.dp))
                    Glyph(icon, size = 24, tint = tint)
                    Spacer(Modifier.height(4.dp))
                    Label(title, 11, if (active) Heavy else Bold, tint)
                }
            }
        }
    }
}

class SongActions(val library: Library, val playback: Playback, val options: (Song) -> Unit)

fun LazyListScope.songRows(songs: List<Song>, actions: SongActions, playlist: Boolean = false, editable: SavedPlaylist? = null) {
    itemsIndexed(songs) { index, song ->
        SongRow(song, song.key == actions.playback.song?.key, { if (playlist) actions.playback.play(songs, index) else actions.playback.playRadio(song) }) {
            if (editable == null) LikeAction(song, actions.library)
            else RemoveTrack(editable, index, actions.library.shelf)
            Action(R.drawable.ic_more_horiz, "Opsi ${song.title}", 24, Grey) { actions.options(song) }
        }
    }
}

@Composable
fun MixGrid(entries: List<Mix>, open: (Mix) -> Unit) {
    val columns = if (LocalTv.current) 5 else 2
    LazyColumn(contentPadding = PaddingValues(start = inset, end = inset, top = 6.dp, bottom = 18.dp),
        verticalArrangement = Arrangement.spacedBy(18.dp)) {
        entries.chunked(columns).forEach { row ->
            item {
                Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                    row.forEach {
                        if (LocalTv.current) TvTile(it, Modifier.weight(1f)) { open(it) }
                        else MixTile(it, Modifier.weight(1f)) { open(it) }
                    }
                    repeat(columns - row.size) { Spacer(Modifier.weight(1f)) }
                }
            }
        }
    }
}


@Composable
private fun MixRow(entries: List<Mix>, openMix: (Mix) -> Unit) {
    LazyRow(contentPadding = PaddingValues(horizontal = inset),
        horizontalArrangement = Arrangement.spacedBy(14.dp)) {
        itemsIndexed(entries, key = { _, mix -> mix.art }) { _, mix ->
            MixTile(mix, Modifier.width(154.dp)) { openMix(mix) }
        }
    }
}
