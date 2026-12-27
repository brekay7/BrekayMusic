package id.brekay.music

import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.edit
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.delay
import kotlinx.coroutines.Dispatchers
import org.json.JSONArray
import kotlinx.coroutines.withContext
import java.time.LocalDate
import kotlin.random.Random

private val jawaSongs by lazy {
    """
    Denny Caknan|Kartonyono Medot Janji|Los Dol|Satru|Satru 2|Cundamani|Klebus|Kalih Welasku|Sugeng Dalu|Widodari|Pamer Bojo|Nemen
    Ndarboy Genk|Mendung Tanpo Udan|Balungan Kere|Ojo Nangis|Ambyar Mak Pyar|Wong Sepele|Koyo Jogja Istimewa
    Guyon Waton|Korban Janji|Perlahan|Sebatas Teman|Menepi|Lungaku|Gagal Move On
    Ngatmombilung|Klebus|Pingal|Nemen|Dadi Siji
    Didi Kempot|Sewu Kutho|Pamer Bojo|Stasiun Balapan|Layang Kangen|Banyu Langit|Cidro|Kalung Emas|Pantai Klayar|Terminal Tirtonadi|Tatu|Suket Teki
    Happy Asmara|Rungkad|Tak Ikhlasno|Apakah Itu Cinta|Sadar Posisi|Ojo Dibandingke|Pecah Seribu
    NDX A.K.A|Sayang|Kimcil Kepolen|Bojoku Ketikung|Nemen|Pamit Kerjo|Kelingan Mantan|Ditinggal Rabi
    Woro Widowati|Ikhlas Ngenteni|Aku Tenang|Mendung Tanpo Udan|Sepine Wengi
    Aftershine|Aku Ikhlas|Yowes Modaro|Kalah|Dudu Lorone Ati|Tekan Semene|Aku Sing Lungo
    Pendhoza|Bojo Galak|Demi Kowe|Ditinggal Rabi
    GildCoustic|Nemen|Ngalah|Kisinan
    Masdddho|Kisinan|Kisinan 2
    """.trimIndent().lines().flatMap { line ->
        val fields = line.split('|')
        fields.drop(1).map { Song(it, fields.first(), "jawa") }
    }
}

internal val jawaArtist by lazy {
    Regex(jawaSongs.map { Regex.escape(it.artist) }.distinct().joinToString("|") +
        "|campursari|koplo jawa|pop jawa|loro ati|denny caknan|guyonwaton|difarina indra|lesthi|lutfiana|jawa viral|lagu jawa|jawa ambyar|gildcoustic|wawes|nabila maharani|jogja hip hop|javanese|koplo ambyar", RegexOption.IGNORE_CASE)
}

private val nonTrack = Regex("""(?i)\b(podcast|reaction|tutorial|review|prank|karaoke|kompilasi|playlist|full album|berita|wawancara|shorts)\b""")

internal fun jawaCandidate(song: Song) = song.seconds in 120..480 && !nonTrack.containsMatchIn(song.title) &&
    jawaArtist.containsMatchIn(song.title + " " + song.artist)

internal fun jawaMix(fresh: List<PodcastEpisode>, day: Long, now: Long): Mix {
    val picks = rankEpisodes(fresh.filter { it.views > 0 && it.published > 0 }, now, limit = 100)
        .map { it.song }.distinctBy { cleanTrack(it.title, it.artist).title.creditKey() }.take(50)
    val songs = (picks + jawaSongs.shuffled(Random(day))).distinctBy { it.key }.distinctBy { it.identity() }.take(50)
    val label = when (picks.size) {
        0 -> "Pilihan Jawa · Koplo"
        50 -> "Populer di YouTube · 30 hari"
        else -> "${picks.size} populer di YouTube + pilihan Jawa"
    }
    return Mix("Jawa Viral", "jawa", songs, label)
}

@Composable
internal fun rememberJawa(source: MusicSource, saver: Boolean, day: Long): Mix {
    val initial = remember(day) { jawaMix(emptyList(), day, 0L) }
    val context = LocalContext.current.applicationContext
    val mix by produceState(initial, source, day, saver) {
        if (source !is YoutubeMusicSource) return@produceState
        val prefs = context.getSharedPreferences("jawa", 0)
        val now = System.currentTimeMillis()
        val cached = withContext(Dispatchers.IO) {
            runCatching {
                val rows = JSONArray(prefs.getString("tracks", "[]"))
                List(rows.length()) { index ->
                    val row = rows.getJSONArray(index)
                    PodcastEpisode(Song.decode(row.getString(0)), row.getLong(1), row.getLong(2))
                }
            }.getOrDefault(emptyList())
        }
        value = jawaMix(cached, day, now)
        if (saver || cached.isNotEmpty() && now - prefs.getLong("updated", 0) in 0..21_600_000) return@produceState
        delay(1400)
        val tracks = withContext(Dispatchers.IO) {
            val since = LocalDate.ofEpochDay(day - 30).toString()
            listOf("lagu pop jawa viral official", "dangdut koplo jawa ambyar terbaru").map { keywords ->
                async { runCatching { source.jawaVideos(keywords, since) }.getOrDefault(emptyList()) }
            }.awaitAll().flatten()
        }
        val ranked = rankEpisodes(tracks + cached, now, limit = 80)
        if (tracks.isNotEmpty() && ranked.isNotEmpty()) {
            value = jawaMix(ranked, day, now)
            withContext(Dispatchers.IO) {
                val rows = JSONArray(ranked.map { JSONArray(listOf(it.song.encode(), it.views, it.published)) })
                prefs.edit { putString("tracks", rows.toString()); putLong("updated", now) }
            }
        }
    }
    return mix
}
