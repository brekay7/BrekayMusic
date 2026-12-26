package id.brekay.music

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.edit
import org.json.JSONArray
import org.json.JSONObject

data class Song(
    val title: String,
    val artist: String,
    val artwork: String,
    val videoId: String = "",
    val seconds: Long = 0,
    val localUri: String = "",
    val localFormat: String = "",
    val sampleRate: Int = 0,
    val podcast: Boolean = false,
    val channelId: String = ""
) {
    val isLocal get() = localUri.isNotEmpty()
    val key = localUri.ifBlank { videoId.ifBlank { "$title · $artist" } }
    internal val normalizedCredit = title.trim().lowercase() to artist.trim().lowercase()
    fun encode(): String = JSONArray(listOf(title, artist, artwork, videoId, seconds, localUri, localFormat, sampleRate, podcast, channelId)).toString()

    companion object {
        fun decode(value: String): Song = JSONArray(value).run {
            Song(getString(0), getString(1), getString(2), getString(3), getLong(4),
                optString(5), optString(6), optInt(7), optBoolean(8), optString(9))
        }
    }
}

class Library(context: Context) {
    private val prefs = context.getSharedPreferences("library", Context.MODE_PRIVATE)
    val shelf = PlaylistShelf(prefs)
    internal val available = Availability(prefs)
    internal val statistics = Statistics(prefs)
    private fun read(field: String) = runCatching {
        val values = JSONArray(prefs.getString(field, "[]"))
        List(values.length()) { Song.decode(values.getString(it)) }
    }.getOrDefault(emptyList())

    private fun write(field: String, songs: List<Song>) {
        prefs.edit { putString(field, JSONArray(songs.map { it.encode() }).toString()) }
    }

    private val folder=context.filesDir
    fun path(song:Song)=java.io.File(folder,java.util.UUID.nameUUIDFromBytes(song.key.toByteArray()).toString())
    fun offline(song:Song)=path(song).takeIf { it.isFile }
    var downloaded by mutableStateOf(read("downloads").filter { offline(it)!=null })
        private set
    internal val downloadsByKey by derivedStateOf { downloaded.associateBy { it.key } }

    @Synchronized
    fun recordDownload(song:Song, add:Boolean){
        downloaded=if(add) (listOf(song)+downloaded).distinctBy{it.key} else downloaded.filterNot{it.key==song.key}
        write("downloads",downloaded)
    }
    internal var eq by mutableStateOf(runCatching {
        EqState(prefs.getBoolean("eqEnabled", false),
            prefs.getString("eq", null)!!.split(",").map { it.toInt() })
    }.getOrDefault(EqState()))
        private set

    internal fun changeEq(value: EqState) {
        if (eq == value) return
        eq = value
        prefs.edit { putBoolean("eqEnabled", value.enabled); putString("eq", value.levels.joinToString(",")) }
    }

    var gapless by mutableStateOf(prefs.getBoolean("gapless", true))
        private set

    var skipSilence by mutableStateOf(prefs.getBoolean("skipSilence", true))
        private set

    fun setSkipSilenceEnabled(enabled: Boolean) {
        skipSilence = enabled
        prefs.edit { putBoolean("skipSilence", enabled) }
    }

    fun setGaplessEnabled(enabled: Boolean) {
        gapless = enabled
        prefs.edit { putBoolean("gapless", enabled) }
    }

    fun forgetFile(song: Song) {
        if (!song.isLocal) return
        val files = read("files").filterNot { it.key == song.key }
        if (liked(song)) toggle(song)
        saveHistory(recent.filterNot { it.key == song.key }, plays - song.key)
        write("files", files)
    }

    var favorites by mutableStateOf(read("favorites"))
        private set
    var recent by mutableStateOf(read("recent"))
        private set
    var keepHistory by mutableStateOf(prefs.getBoolean("history", true))
        private set
    var dataSaver by mutableStateOf(prefs.getBoolean("saver", false))
        private set

    private var preference by mutableStateOf(AudioQuality.entries.find { it.name == prefs.getString("quality", null) }
        ?: AudioQuality.VERY_HIGH)
    val quality get() = if (dataSaver) AudioQuality.LOW else preference
    var fadeMs by mutableStateOf(prefs.getInt("fadeMs", 1200))
        private set

    fun setTransition(duration: Int) {
        fadeMs = duration.coerceIn(0, 5000)
        prefs.edit { putInt("fadeMs", fadeMs) }
    }

    fun chooseQuality(level: AudioQuality) {
        if (level != AudioQuality.LOW && dataSaver) saveData(false)
        preference = level
        prefs.edit { putString("quality", level.name) }
    }

    private val favoriteKeys by derivedStateOf { favorites.mapTo(mutableSetOf()) { it.key } }
    fun liked(song: Song) = song.key in favoriteKeys

    fun toggle(song: Song) {
        favorites = if (liked(song)) favorites.filterNot { it.key == song.key }
            else listOf(song) + favorites
        write("favorites", favorites)
    }

    // Older installations have the last 60 songs but no per-track counters.
    var plays by mutableStateOf(run {
        val saved = runCatching { JSONObject(prefs.getString("plays", "{}")!!) }.getOrDefault(JSONObject())
        recent.associate { it.key to saved.optInt(it.key, 1).coerceAtLeast(1) }
    })
        private set
    var topArtist by mutableStateOf(prefs.getString("top", "").orEmpty())
        private set

    private fun saveHistory(songs: List<Song>, counts: Map<String, Int>) {
        recent = songs
        plays = songs.associate { it.key to counts.getValue(it.key) }
        topArtist = songs.filterNot { it.isLocal }.groupBy { it.artist }
            .maxByOrNull { (_, tracks) -> tracks.sumOf { plays.getValue(it.key) } }?.key.orEmpty()
        prefs.edit {
            putString("recent", JSONArray(songs.map { it.encode() }).toString())
            putString("plays", JSONObject(plays).toString())
            putString("top", topArtist)
            remove("counts")
        }
    }

    fun played(song: Song) {
        if (!keepHistory) return
        val songs = (listOf(song) + recent.filterNot { it.key == song.key }).take(60)
        saveHistory(songs, plays + (song.key to (plays.getOrDefault(song.key, 0) + 1)))
    }

    fun clearHistory() = saveHistory(emptyList(), emptyMap())

    fun enableHistory(enabled: Boolean) {
        keepHistory = enabled
        prefs.edit { putBoolean("history", enabled) }
    }

    fun saveData(enabled: Boolean) {
        dataSaver = enabled
        prefs.edit { putBoolean("saver", enabled) }
    }
}

data class Mix(val name: String, val art: String, val songs: List<Song>, val category: String = "") {
    val artists get() = songs.asSequence().distinctBy { it.artist }.take(3).joinToString(", ") { it.artist }
}

private fun mix(name: String, art: String, vararg tracks: Pair<String, String>) =
    Mix(name, art, tracks.map { (title, artist) -> Song(title, artist, art) })

// Editorial selections. Resolve each song against YouTube Music only when needed.
internal val originalMixes = listOf(
    mix("Indie Lokal", "indie",
        "Evaluasi" to "Hindia", "Nina" to ".Feast", "33x" to "Perunggu",
        "Zona Nyaman" to "Fourtwnty", "Pilihanku" to "Maliq & D'Essentials",
        "Pilu Membiru" to "Kunto Aji",
        "Rumah ke Rumah" to "Hindia",
        "Secukupnya" to "Hindia",
        "Berdansalah, Karir Ini Tak Ada Artinya" to "Hindia",
        "Rayuan Perempuan Gila" to "Nadin Amizah",
        "Sesuatu di Jogja" to "Adhitia Sofyan",
        "Bunga Tidur" to "Tulus",
        "Fana Merah Jambu" to "Fourtwnty",
        "Akad" to "Payung Teduh",
        "Untuk Perempuan yang Sedang Dalam Pelukan" to "Payung Teduh",
        "Dari Planet Lain" to "Sal Priadi",
        "Terbuang Dalam Waktu" to "Barasuara",
        "Ruang Sendiri" to "Tulus",
        "Lagu Pejalan" to "Sisir Tanah",
        "Desember" to "Efek Rumah Kaca"),
    mix("Pop Santai", "pop",
        "Sorai" to "Nadin Amizah", "Monokrom" to "Tulus", "Bertaut" to "Nadin Amizah",
        "Rehat" to "Kunto Aji", "Lantas" to "Juicy Luicy", "Jiwa Yang Bersedih" to "Ghea Indrawari",
        "Satu-Satu" to "Idgitaf",
        "Tutur Batin" to "Yura Yunita",
        "Komang" to "Raim Laode",
        "Teman Hidup" to "Tulus",
        "Bergema Sampai Selamanya" to "Nadhif Basalamah",
        "Mata ke Hati" to "HIVI!",
        "Bahagia" to "GAC",
        "Remaja" to "HIVI!",
        "Risalah Hati" to "Dewa 19",
        "Pesawat Kertas 365 Hari" to "JKT48",
        "Kisah Romantis" to "Glenn Fredly",
        "Manusia Kuat" to "Tulus",
        "Dia" to "Anji",
        "Malaikat Juga Tahu" to "Dee Lestari"),
    mix("Tengah Malam", "larut",
        "lowkey" to "NIKI", "Snooze" to "SZA", "Best Part" to "Daniel Caesar",
        "Japanese Denim" to "Daniel Caesar", "Sofia" to "Clairo", "Location" to "Khalid",
        "Every Summertime" to "NIKI",
        "Backburner" to "NIKI",
        "Get You" to "Daniel Caesar",
        "Good Days" to "SZA",
        "Pink + White" to "Frank Ocean",
        "The Night We Met" to "Lord Huron",
        "Slow Dancing in the Dark" to "Joji",
        "The Most Beautiful Thing" to "Bruno Major",
        "My Love Mine All Mine" to "Mitski",
        "Nothing" to "Bruno Major",
        "From The Start" to "Laufey",
        "Space Song" to "Beach House",
        "Apocalypse" to "Cigarettes After Sex",
        "Glue Song" to "beabadoobee"),
    mix("Senja Teduh", "pulang",
        "Sampai Jadi Debu" to "Banda Neira", "Resah" to "Payung Teduh", "Rumpang" to "Nadin Amizah",
        "Pamit" to "Tulus", "Waktu Yang Salah" to "Fiersa Besari", "Amin Paling Serius" to "Sal Priadi",
        "Gala bunga matahari" to "Sal Priadi",
        "Dunia Tipu-Tipu" to "Yura Yunita",
        "Beranjak Dewasa" to "Nadin Amizah",
        "Sementara" to "Float",
        "Ikat Aku di Tulang Belikatmu" to "Sal Priadi",
        "Untuk Hati yang Terluka" to "Isyana Sarasvati",
        "Jakarta Hari Ini" to "For Revenge",
        "Kembali Pulang" to "Suara Kayu",
        "Kita ke Sana" to "Hindia",
        "Pulang" to "Float",
        "Sebuah Kisah Klasik" to "Sheila On 7",
        "Mendarah" to "Nadin Amizah",
        "Celengan Rindu" to "Fiersa Besari",
        "Hanya Rindu" to "Andmesh"),
    mix("Distorsi", "riuh",
        "Membasuh" to "Hindia", "Kuning" to "Efek Rumah Kaca", "Laskar Pelangi" to "Nidji",
        "Peradaban" to ".Feast", "Jengah" to "Pas Band", "Bendera" to "Cokelat",
        "Berita Kehilangan" to ".Feast",
        "Kami Belum Tentu" to ".Feast",
        "Arteri" to ".Feast",
        "Balerina" to "Efek Rumah Kaca",
        "Cinta Melulu" to "Efek Rumah Kaca",
        "Beraksi" to "Kotak",
        "Pelangi di Matamu" to "Jamrud",
        "Terbang" to "Kotak",
        "Jadilah Legenda" to "Superman Is Dead",
        "Musnah" to "Andra & The Backbone",
        "Hitamku" to "Andra & The Backbone",
        "Bahas Bahasa" to "Barasuara",
        "Terlalu Manis" to "Slank",
        "Sobat" to "Padi"),
    mix("Fokus Penuh", "fokus",
        "Experience" to "Ludovico Einaudi", "River Flows in You" to "Yiruma", "Ambre" to "Nils Frahm",
        "Nuvole Bianche" to "Ludovico Einaudi", "Kiss the Rain" to "Yiruma", "On the Nature of Daylight" to "Max Richter",
        "Una Mattina" to "Ludovico Einaudi",
        "Divenire" to "Ludovico Einaudi",
        "Primavera" to "Ludovico Einaudi",
        "Le Onde" to "Ludovico Einaudi",
        "May Be" to "Yiruma",
        "Love Me" to "Yiruma",
        "Reminiscent" to "Yiruma",
        "Near Light" to "Ólafur Arnalds",
        "Saman" to "Ólafur Arnalds",
        "Says" to "Nils Frahm",
        "Written on the Sky" to "Max Richter",
        "We Move Lightly" to "Dustin O'Halloran",
        "Comptine d'un autre été" to "Yann Tiersen",
        "Avril 14th" to "Aphex Twin"),
    mix("Nostalgia", "nostalgia",
        "Dan" to "Sheila On 7", "Kangen" to "Dewa 19", "Semua Tentang Kita" to "Peterpan",
        "Sempurna" to "Andra & The Backbone", "Ingatlah Hari Ini" to "Project Pop", "Kasih Tak Sampai" to "Padi",
        "Sephia" to "Sheila On 7",
        "Anugerah Terindah yang Pernah Kumiliki" to "Sheila On 7",
        "Kisah Kasih di Sekolah" to "Chrisye",
        "Separuh Nafas" to "Dewa 19",
        "Pupus" to "Dewa 19",
        "Menghapus Jejakmu" to "Peterpan",
        "Mungkin Nanti" to "Peterpan",
        "Ruang Rindu" to "Letto",
        "Kenangan Terindah" to "Samsons",
        "Saat Kau Pergi" to "BCL",
        "Demi Waktu" to "Ungu",
        "Seberapa Pantas" to "Sheila On 7",
        "Mimpi yang Sempurna" to "Peterpan",
        "Kisah Cintaku" to "Chrisye"),
    mix("Lantai Dansa", "dance",
        "Levitating" to "Dua Lipa", "One More Time" to "Daft Punk", "Blinding Lights" to "The Weeknd",
        "The Nights" to "Avicii", "Latch" to "Disclosure", "Rather Be" to "Clean Bandit",
        "Don't Start Now" to "Dua Lipa",
        "Physical" to "Dua Lipa",
        "Wake Me Up" to "Avicii",
        "Levels" to "Avicii",
        "Summer" to "Calvin Harris",
        "Titanium" to "David Guetta",
        "Dynamite" to "BTS",
        "Watermelon Sugar" to "Harry Styles",
        "Midnight City" to "M83",
        "Starboy" to "The Weeknd",
        "Feel So Close" to "Calvin Harris",
        "Get Lucky" to "Daft Punk",
        "On My Mind" to "Ellie Goulding",
        "Can't Stop the Feeling!" to "Justin Timberlake"),
    mix("Patah Hati", "sunyi",
        "Hati-Hati di Jalan" to "Tulus", "Sisa Rasa" to "Mahalini", "Tak Segampang Itu" to "Anggi Marito",
        "Pesan Terakhir" to "Lyodra", "Usai" to "Tiara Andini", "Tak Ingin Usai" to "Keisya Levronka",
        "Tak Ingin Sendiri" to "Dian Piesesha",
        "Melawan Restu" to "Mahalini",
        "Tak Dianggap" to "Lyodra",
        "Sial" to "Mahalini",
        "Trauma" to "Elsya",
        "Kisah Sempurna" to "Mahalini",
        "Usik" to "Feby Putri",
        "Kali Kedua" to "Raisa",
        "Satu Bulan" to "Bernadya",
        "Untungnya, Hidup Harus Tetap Berjalan" to "Bernadya",
        "Bukti" to "Virgoun",
        "Selamat Tinggal" to "Virgoun",
        "Terlukis Indah" to "Rizky Febian",
        "Hampa" to "Ari Lasso")
)

val mixes = originalMixes.map { mix ->
    val extra = additionalTracks(mix.art).shuffled(kotlin.random.Random(mix.art.hashCode()))
    mix.copy(songs = (mix.songs + extra).distinctBy { it.identity() })
}

val moods = linkedMapOf(
    "Semua" to listOf(0, 1, 2, 3, 4, 5, 6, 7, 8),
    "Santai" to listOf(3, 1, 2, 5, 6),
    "Semangat" to listOf(7, 4, 0, 6, 1),
    "Galau" to listOf(8, 3, 2, 1, 0),
    "Fokus" to listOf(5, 2, 3, 1, 8)
)
