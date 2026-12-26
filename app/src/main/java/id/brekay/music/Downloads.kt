@file:androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)

package id.brekay.music

import android.os.SystemClock
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.okhttp.OkHttpDataSource
import kotlinx.coroutines.*
import java.io.File
import java.io.IOException
import java.util.Locale
import java.util.concurrent.TimeUnit

internal data class Transfer(
    val song: Song, val received: Long = 0, val total: Long = -1, val status: String = "",
    val failed: Boolean = false
) {
    val fraction get() = if (total > 0) (received.toFloat() / total).coerceIn(0f, 1f) else null
    private fun size(n: Long) = String.format(Locale.forLanguageTag("id-ID"), "%.1f MB", n / 1_000_000.0)
    val label get() = when {
        status.isNotBlank() -> status
        total > 0 -> "${(100 * received / total).coerceIn(0, 100)}%  ·  ${size(received)} / ${size(total)}"
        else -> "${size(received)} diunduh"
    }
}

internal suspend fun fetchAudio(song: Song, source: DataSource, temp: File,
    report: suspend (Transfer) -> Unit) {
    try {
        val total = source.open(DataSpec(requireNotNull(song.mediaItem().localConfiguration).uri))
        var received = 0L
        var last = SystemClock.elapsedRealtime()
        report(Transfer(song, received, total))
        temp.outputStream().buffered(128 * 1024).use { out ->
            val buffer = ByteArray(64 * 1024)
            while (true) {
                currentCoroutineContext().ensureActive()
                val count = source.read(buffer, 0, buffer.size)
                if (count < 0) break
                out.write(buffer, 0, count)
                received += count
                val now = SystemClock.elapsedRealtime()
                if (now - last >= 180) {
                    report(Transfer(song, received, total))
                    last = now
                }
            }
        }
        if (received == 0L || total >= 0 && received != total) throw IOException("Incomplete download")
        report(Transfer(song, received, received))
    } finally {
        runCatching { source.close() }
    }
}

internal data class DownloadBatch(val id: String, val name: String, val tracks: List<Song>)

internal fun downloadable(songs: List<Song>) = songs.filterNot { it.isLocal }.distinctBy { it.key }

// All queue mutations run on Main. Only two workers access storage and the network at once.
internal class Transfers(private val library: Library, private val resolver: StreamResolver,
    private val source: (() -> DataSource)? = null) {
    private val scope = MainScope()
    private val waiting = linkedMapOf<String, Song>()
    private val running = mutableMapOf<String, Job>()
    // A song can be requested by several playlists and by the player (null).
    private val owners = mutableMapOf<String, MutableSet<String?>>()
    private val remaining = mutableMapOf<String, Int>()
    val batches = mutableStateMapOf<String, DownloadBatch>()
    val states = mutableStateMapOf<String, Transfer>()
    val failedKeys by derivedStateOf(structuralEqualityPolicy()) {
        states.values.filter { it.failed }.mapTo(mutableSetOf()) { it.song.key }
    }
    private val http by lazy { OkHttpDataSource.Factory(client.newBuilder().callTimeout(0, TimeUnit.SECONDS).build()) }

    fun start(song: Song) {
        enqueue(song, null)
        pump()
    }

    fun startAll(id: String, name: String, songs: List<Song>) {
        if (id in batches) return
        val tracks = downloadable(songs)
        val count = tracks.count { enqueue(it, id) }
        if (count == 0) return
        batches[id] = DownloadBatch(id, name, tracks)
        remaining[id] = count
        pump()
    }

    private fun enqueue(song: Song, owner: String?): Boolean {
        val key = song.key
        if (song.isLocal || key in library.downloadsByKey || running[key]?.isCancelled == true) return false
        owners[key]?.let { return it.add(owner) }
        owners[key] = mutableSetOf(owner)
        waiting[key] = song
        states[key] = Transfer(song, status = "Dalam antrean")
        return true
    }

    fun cancelAll(id: String) {
        val batch = batches.remove(id) ?: return
        remaining.remove(id)
        for (song in batch.tracks) {
            val subscribers = owners[song.key] ?: continue
            if (subscribers.remove(id) && subscribers.isEmpty()) cancel(song)
        }
    }

    fun cancel(song: Song) {
        val key = song.key
        val job = running[key]
        if (job == null) {
            waiting.remove(key)
            states.remove(key)
            finish(key)
        } else {
            states[key] = Transfer(song, status = "Membatalkan…")
            job.cancel()
        }
    }

    private fun finish(key: String) {
        for (id in owners.remove(key).orEmpty()) {
            if (id == null) continue
            val count = remaining.getValue(id) - 1
            if (count == 0) {
                remaining.remove(id)
                batches.remove(id)
            } else remaining[id] = count
        }
    }

    private fun pump() {
        while (running.size < 2 && waiting.isNotEmpty()) {
            val key = waiting.keys.first()
            val song = waiting.remove(key) ?: continue
            val job = scope.launch(start = CoroutineStart.LAZY) {
                try {
                    states[key] = Transfer(song, status = "Menyiapkan…")
                    withContext(Dispatchers.IO) { download(song) }
                } catch (cancel: CancellationException) {
                    throw cancel
                } catch (_: Exception) {
                    ensureActive()
                    states[key] = Transfer(song, failed = true)
                    resolver.invalidate(song)
                }
            }
            running[key] = job
            job.invokeOnCompletion {
                running.remove(key)
                if (states[key]?.failed != true) states.remove(key)
                finish(key)
                pump()
            }
            job.start()
        }
    }

    private suspend fun download(song: Song) {
        val dest = library.path(song)
        if (dest.isFile && dest.length() > 0) {
            library.recordDownload(withResolvedArt(song), true)
            return
        }
        val temp = File(dest.path + ".part")
        try {
            val input = source?.invoke() ?: MusicDataSource(http.createDataSource(), resolver, allowOffline = false)
            fetchAudio(song, input, temp) { state ->
                withContext(Dispatchers.Main.immediate) { states[song.key] = state }
            }
            currentCoroutineContext().ensureActive()
            check(temp.renameTo(dest))
            library.recordDownload(withResolvedArt(song), true)
        } finally {
            temp.delete()
        }
    }
}

@Composable
internal fun Download(song: Song, library: Library, inCollection: Boolean = false, accent: Color = Accent) {
    val transfers = (LocalContext.current.applicationContext as BrekayApp).transfers
    val state by remember(transfers, song.key) {
        derivedStateOf(structuralEqualityPolicy()) { transfers.states[song.key] }
    }
    val transfer = state
    val saved by remember(library, song.key) {
        derivedStateOf { song.key in library.downloadsByKey }
    }
    if (transfer != null && !transfer.failed) {
        val width = if (inCollection) Modifier.fillMaxWidth() else Modifier.widthIn(max = 245.dp)
        Row(width, verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f).padding(start = if (inCollection) 0.dp else 10.dp)) {
                Label(transfer.label, 12, Bold, accent, lines = 2)
                Spacer(Modifier.height(5.dp))
                val progress = transfer.fraction
                if (progress == null) LinearProgressIndicator(Modifier.fillMaxWidth(), color = accent, trackColor = Surface)
                else LinearProgressIndicator(progress = { progress }, modifier = Modifier.fillMaxWidth(),
                    color = accent, trackColor = Surface)
            }
            Action(R.drawable.ic_close, "Batalkan unduhan", 20) { transfers.cancel(song) }
        }
    } else {
        Row(verticalAlignment = Alignment.CenterVertically) {
            TextButton(modifier = Modifier.tvFocus(true), onClick = {
                if (saved) {
                    if (library.offline(song)?.delete() != false) library.recordDownload(song, false)
                } else transfers.start(song)
            }) {
                Label(when {
                    saved -> "Hapus unduhan"
                    transfer?.failed == true -> "Gagal · Ulangi"
                    else -> "Unduh"
                }, 13, Bold, accent)
            }
            if (transfer?.failed == true) Action(R.drawable.ic_close, "Tutup", 20) { transfers.cancel(song) }
        }
    }
}

@Composable
internal fun OfflineCollection(actions: SongActions) {
    val transfers = (LocalContext.current.applicationContext as BrekayApp).transfers
    val pending by remember(transfers) {
        derivedStateOf(structuralEqualityPolicy()) { transfers.states.values.map { it.song } }
    }
    val saved = actions.library.downloaded
    if (saved.isEmpty() && pending.isEmpty()) {
        EmptyState(R.drawable.ic_library_music, "Belum ada unduhan",
            "Pilih Unduh di pemutar untuk mendengarkan tanpa internet.")
        return
    }
    LazyColumn(contentPadding = PaddingValues(bottom = inset)) {
        items(transfers.batches.values.toList(), key = { "batch:${it.id}" }) { batch ->
            Column(Modifier.fillMaxWidth().padding(horizontal = inset, vertical = 6.dp)) {
                Label(batch.name, 16, Heavy)
                DownloadAll(batch.id, batch.name, batch.tracks, actions.library)
            }
        }
        if (pending.isNotEmpty()) {
            item { Heading("Proses unduhan") }
            items(pending, key = { it.key }) { song ->
                Row(Modifier.fillMaxWidth().padding(start = inset, end = 10.dp, top = 14.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    SongCover(song, Modifier.size(72.dp).clip(RoundedCornerShape(10.dp)))
                    Spacer(Modifier.width(14.dp))
                    Column(Modifier.weight(1f)) {
                        SongTitle(song, Modifier.fillMaxWidth().padding(end = 8.dp))
                        Download(song, actions.library, inCollection = true)
                    }
                }
            }
        }
        if (saved.isNotEmpty()) item { Heading("Tersimpan") }
        songRows(saved, actions, playlist = true)
    }
}

@Composable
internal fun DownloadAll(id: String, name: String, songs: List<Song>, library: Library,
    transfers: Transfers = (LocalContext.current.applicationContext as BrekayApp).transfers) {
    val batch = transfers.batches[id]
    val tracks = batch?.tracks ?: remember(songs) { downloadable(songs) }
    if (tracks.isEmpty()) return
    val saved = library.downloadsByKey
    val complete = remember(tracks, saved) { tracks.count { it.key in saved } }
    val failures = transfers.failedKeys
    val failed = remember(tracks, failures) { tracks.count { it.key in failures } }
    if (batch != null) {
        Row(Modifier.fillMaxWidth().padding(top = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Label("$complete dari ${tracks.size} tersimpan" + if (failed > 0) " · $failed gagal" else "",
                    13, Bold, Accent, lines = 2)
                Spacer(Modifier.height(6.dp))
                LinearProgressIndicator(progress = { complete.toFloat() / tracks.size },
                    modifier = Modifier.fillMaxWidth(), color = Accent, trackColor = Surface)
            }
            TextButton(modifier = Modifier.tvFocus(true), onClick = { transfers.cancelAll(id) }) { Label("Batalkan", 13, Bold, Accent) }
        }
    } else if (complete == tracks.size) {
        Label("Semua ${tracks.size} lagu tersedia offline", 13, Bold, Accent, Modifier.padding(vertical = 10.dp))
    } else {
        TextButton(modifier = Modifier.tvFocus(true), onClick = { transfers.startAll(id, name, tracks) }) {
            Glyph(R.drawable.ic_download, size = 19, tint = Accent)
            Spacer(Modifier.width(8.dp))
            Label(when {
                failed > 0 && failed + complete == tracks.size -> "Ulangi $failed unduhan gagal"
                complete > 0 -> "Unduh sisa ${tracks.size - complete} lagu"
                else -> "Unduh semua"
            }, 14, Bold, Accent)
        }
    }
}
