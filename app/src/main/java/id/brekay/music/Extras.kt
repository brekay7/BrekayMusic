package id.brekay.music

import android.content.Context
import android.graphics.Bitmap
import android.media.MediaMetadataRetriever
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.core.graphics.drawable.toBitmap
import androidx.core.net.toUri
import coil.compose.AsyncImage
import coil.imageLoader
import coil.request.ImageRequest
import coil.request.SuccessResult
import coil.size.Scale
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit

private val coverRequests = Semaphore(2)
private val googleSize = Regex("=w[0-9]+-h[0-9]+")
private val appleSize = Regex("/[0-9]+x[0-9]+bb[.]jpg$")
internal fun thumbnail(url: String) = when {
    "googleusercontent.com/" in url || "ggpht.com/" in url -> url.replace(googleSize, "=w320-h320")
    "mzstatic.com/" in url -> url.replace(appleSize, "/320x320bb.jpg")
    else -> url
}
private val matches = android.util.LruCache<String, Song>(128)

private val resolvedLocks = Array(32) { Any() }
internal fun forgetMatch(song: Song) { matches.remove(song.key) }
internal fun rememberMatch(song: Song, found: Song) {
    if (song.videoId.isBlank() && !song.isLocal) matches.put(song.key, found)
}

fun resolve(song: Song, source: MusicSource): Song {
    if (song.videoId.isNotBlank() || song.isLocal) return song
    matches[song.key]?.let { return it }
    // The service and cover loader can request the same catalog song concurrently.
    synchronized(resolvedLocks[song.key.hashCode() and 31]) {
        matches[song.key]?.let { return it }
        val clean = cleanTrack(song.title, song.artist)
        val queries = listOf("${clean.title} ${clean.artist}", "${clean.artist.primary()} ${clean.title}").distinct()
        for (query in queries) {
            val result = source.search(query).filter { it.videoId.isNotBlank() }
            val found = YoutubeMusicSource.matchSong(song, result) ?: continue
            rememberMatch(song, found)
            return found
        }
        throw java.io.IOException("No matching title and artist")
    }
}

internal fun coverUrls(original: String, id: String, full: Boolean): List<String> {
    val safeId = id.takeIf { it.matches(Regex("[A-Za-z0-9_-]{11}")) }
    val base = safeId?.let { "https://i.ytimg.com/vi/$it" }
    val direct = original.takeIf { it.startsWith("https://") }
    val hd = if (direct == null) null else if (!full) thumbnail(direct)
        else if ("googleusercontent.com/" in direct || "ggpht.com/" in direct)
            direct.replace(googleSize, "=w1080-h1080") else direct
    val max = if (full && base != null && (direct == null || "ytimg.com/" in direct)) "$base/maxresdefault.jpg" else null
    return listOfNotNull(max, hd, direct, base?.let { "$it/hqdefault.jpg" }).distinct()
}

@Composable
private fun rememberCoverSources(song: Song, full: Boolean): List<Any> {
    val context = LocalContext.current
    val app = context.applicationContext as BrekayApp
    val direct = song.artwork.takeIf { it.startsWith("https://") }
    val stored by remember(app, song.key) {
        derivedStateOf(structuralEqualityPolicy()) {
            app.library.downloadsByKey[song.key]?.artwork?.takeIf { it.startsWith("https://") }
        }
    }
    var resolved by remember(song.key) { mutableStateOf(matches[song.key]) }
    val available = direct ?: resolved?.artwork?.takeIf { it.startsWith("https://") } ?: stored
    if (available == null && !song.isLocal && song.videoId.isEmpty() &&
        context is MainActivity && (full || !app.library.dataSaver)) {
        LaunchedEffect(song, full) {
            if (!full) delay(900)
            suspend fun find() = withContext(Dispatchers.IO) {
                runCatching { resolve(song, app.source) }.getOrNull()
            }
            resolved = if (full) find() else coverRequests.withPermit { find() }
        }
    }
    val original = available ?: song.artwork
    val embedded = if (!song.isLocal) null else key(song.localUri) {
        produceState<ByteArray?>(null) {
            value = withContext(Dispatchers.IO) {
                runCatching {
                    val reader = MediaMetadataRetriever()
                    try {
                        reader.setDataSource(app, song.localUri.toUri())
                        reader.embeddedPicture
                    } finally { reader.release() }
                }.getOrNull()
            }
        }.value
    }
    val id = song.videoId.ifBlank { resolved?.videoId.orEmpty() }
    return remember(original, id, embedded, full) {
        if (embedded != null) listOf(embedded) else coverUrls(original, id, full)
    }
}

@Composable
fun SongCover(song: Song, modifier: Modifier) {
    val sources = rememberCoverSources(song, false)
    var index by remember(song.key, sources) { mutableIntStateOf(0) }
    Box(modifier, Alignment.Center) {
        if (index >= sources.size) FallbackCover(song, false, Modifier.matchParentSize())
        sources.getOrNull(index)?.let { model ->
            AsyncImage(model, null, Modifier.matchParentSize().background(MixGradient), contentScale = ContentScale.Crop,
                onError = { index++ })
        }
    }
}

internal data class PlayingArtwork(val image: ImageBitmap? = null, val colors: CoverColors = BrekayColors)

// Decode once for the current track. The player, mini player and lyrics all use this
// result, including when a track changes without leaving the lyrics screen.
internal suspend fun loadPlayingArtwork(context: Context, sources: List<Any>, full: Boolean): PlayingArtwork? {
    for (source in sources) {
        currentCoroutineContext().ensureActive()
        val request = ImageRequest.Builder(context).data(source).size(if (full) 1080 else 192)
            .scale(Scale.FILL).allowHardware(false).bitmapConfig(Bitmap.Config.ARGB_8888).build()
        val response = context.imageLoader.execute(request) as? SuccessResult ?: continue
        return withContext(Dispatchers.Default) {
            val bitmap = response.drawable.toBitmap()
            val colors = runCatching { extractCoverColors(bitmap) }.getOrDefault(BrekayColors)
            PlayingArtwork(bitmap.asImageBitmap(), colors)
        }
    }
    return null
}

@Composable
internal fun rememberPlayingArtwork(song: Song, full: Boolean): PlayingArtwork {
    val context = LocalContext.current.applicationContext
    // Keep the HD image after collapsing the player until the next song.
    var upgraded by remember(song.key) { mutableStateOf(full) }
    if (full && !upgraded) SideEffect { upgraded = true }
    val hd = full || upgraded
    val sources = rememberCoverSources(song, hd)
    var art by remember(song.key, song.artwork) { mutableStateOf(PlayingArtwork()) }
    LaunchedEffect(song.key, song.artwork, sources, hd) {
        val loaded = loadPlayingArtwork(context, sources, hd)
        if (loaded != null) art = loaded
    }
    return art
}

@Composable
internal fun PlayingCover(song: Song, art: PlayingArtwork, modifier: Modifier, full: Boolean) {
    if (art.image != null) Image(art.image, null, modifier, contentScale = ContentScale.Crop)
    else FallbackCover(song, full, modifier)
}

internal fun withResolvedArt(song: Song) = song.copy(artwork = matches[song.key]?.artwork?.ifBlank { song.artwork } ?: song.artwork)
