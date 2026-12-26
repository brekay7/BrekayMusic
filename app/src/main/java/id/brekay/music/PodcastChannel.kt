package id.brekay.music

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.schabi.newpipe.extractor.ServiceList.YouTube
import org.schabi.newpipe.extractor.channel.tabs.ChannelTabs
import org.schabi.newpipe.extractor.stream.StreamInfoItem

private val canonicalChannel = Regex("UC[A-Za-z0-9_-]{22}")
internal fun channelFrom(url: String?) = url.orEmpty().substringAfter("/channel/", "")
    .substringBefore('/').substringBefore('?').takeIf(canonicalChannel::matches).orEmpty()

internal fun PodcastSource.moreFrom(seed: Song): List<PodcastEpisode> {
    // Old saved episodes may predate the channel field. Match their video ID first.
    val id = seed.channelId.takeIf(canonicalChannel::matches)
        ?: episodes(seed.title).firstOrNull { it.song.videoId == seed.videoId }?.song?.channelId
            ?.takeIf(canonicalChannel::matches) ?: return emptyList()
    val channel = YouTube.getChannelTabExtractorFromId("channel/$id", ChannelTabs.VIDEOS)
    channel.fetchPage()
    return channel.initialPage.items.filterIsInstance<StreamInfoItem>().mapNotNull {
        it.toEpisode(minDuration = 1, fromChannel = id, channelName = seed.artist)
    }.filter { it.song.videoId != seed.videoId }.distinctBy { it.song.videoId }
}

@Composable
internal fun ChannelLink(song: Song, open: () -> Unit) {
    Row(Modifier.clip(RoundedCornerShape(18.dp)).tvFocus().clickable(onClick = open)
        .heightIn(min = 38.dp).padding(horizontal = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        Label(song.artist, 15, Heavy, Accent, Modifier.weight(1f, fill = false))
        Glyph(R.drawable.ic_chevron_right, "Video kanal ${song.artist}", 19, Accent)
    }
}

@Composable
internal fun PodcastChannel(seed: Song, close: () -> Unit, watch: (Song) -> Unit,
    listen: (List<Song>, Int) -> Unit, load: (Song) -> List<PodcastEpisode>) {
    val tv = LocalTv.current
    val focus = remember { FocusRequester() }
    var attempt by remember { mutableIntStateOf(0) }
    var loading by remember(seed) { mutableStateOf(true) }
    var list by remember(seed) { mutableStateOf(emptyList<PodcastEpisode>()) }
    val tracks = remember(list) { list.map { it.song } }
    BackHandler(onBack = close)
    LaunchedEffect(seed, attempt) {
        loading = true
        list = try { withContext(Dispatchers.IO) { load(seed) } }
            catch (e: CancellationException) { throw e } catch (_: Exception) { emptyList() }
        loading = false
    }
    Column(Modifier.fillMaxSize().brekayBackground().safeDrawingPadding()
        .padding(horizontal = if (tv) 36.dp else 4.dp).focusRequester(focus)) {
        PageTitle(seed.artist, close)
        Label("Video lain dari kanal ini", 16, Bold, Accent, Modifier.padding(start = inset, bottom = 14.dp))
        if (loading || list.isEmpty()) {
            Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
                if (loading) CircularProgressIndicator(color = Accent) else {
                    Label("Video kanal belum tersedia.", 15, Bold)
                    Spacer(Modifier.height(14.dp))
                    TvButton("Coba lagi") { attempt++ }
                }
            }
        } else {
            LazyVerticalGrid(GridCells.Fixed(if (tv) 3 else 1), contentPadding = PaddingValues(horizontal = inset, vertical = 10.dp),
                horizontalArrangement = Arrangement.spacedBy(14.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                itemsIndexed(list, key = { _, e -> e.song.videoId }) { index, ep ->
                    EpisodeCard(ep, index, { watch(ep.song) }, { listen(tracks, index) }, null)
                }
            }
        }
    }
    LaunchedEffect(tv) { if (tv) { withFrameNanos { }; focus.requestFocus() } }
}
