package id.brekay.music

import androidx.compose.runtime.*
import kotlinx.coroutines.Dispatchers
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
        "|campursari|koplo jawa|pop jawa|loro ati|denny caknan|guyonwaton|difarina indra|lesthi|lutfiana", RegexOption.IGNORE_CASE)
}

internal fun jawaMix(fresh: List<PodcastEpisode>, day: Long, now: Long): Mix {
    val picks = rankEpisodes(fresh, now).map { it.song }
    val songs = (picks + jawaSongs.shuffled(Random(day))).distinctBy { it.key }.distinctBy { it.identity() }.take(50)
    return Mix("Jawa Lagi Ramai", "jawa", songs, if (picks.isEmpty()) "Pilihan Jawa · Koplo" else "Pop Jawa · Koplo terbaru")
}

@Composable
internal fun rememberJawa(source: MusicSource, saver: Boolean, day: Long): Mix {
    val initial = remember(day) { jawaMix(emptyList(), day, 0L) }
    val mix by produceState(initial, source, day, saver) {
        if (saver || source !is YoutubeMusicSource) {
            value = initial
            return@produceState
        }
        val tracks = withContext(Dispatchers.IO) {
            runCatching { source.jawaVideos(LocalDate.ofEpochDay(day - 30).toString()) }.getOrDefault(emptyList())
        }
        value = jawaMix(tracks, day, System.currentTimeMillis())
    }
    return mix
}
