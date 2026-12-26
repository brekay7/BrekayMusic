package id.brekay.music

// One artist per line. Each title resolves through the same playback path as a search result.
internal fun additionalTracks(art: String): List<Song> {
    val credits = when (art) {
        "indie" -> """
            Hindia|Cincin|Mata Air|Besok Mungkin Kita Sampai
            Perunggu|Kalibata, 2012|Biang Lara|Tarung Bebas
            Kunto Aji|Sulung|Topik Semalam|Mercusuar|Konon Katanya
            Fourtwnty|Kusut|Aku Tenang|Hitam Putih|Realita
            Payung Teduh|Angin Pujaan Hujan|Menuju Senja|Berdua Saja
            Nadin Amizah|Semua Aku Dirayakan|Taruh
            Efek Rumah Kaca|Cinta Melulu|Sebelah Mata|Di Udara
            Reality Club|Anything You Want|Alexandra|Is It the Answer?
            Danilla|Berdistraksi|Ada di Sana|Senja di Ambang Pilu
            Fiersa Besari|April|Waktu Yang Salah
        """
        "pop" -> """
            Tulus|Sepatu|Sewindu|Gajah|Interaksi
            Yura Yunita|Intuisi|Harus Bahagia|Merakit
            HIVI!|Siapkah Kau 'Tuk Jatuh Cinta Lagi|Orang Ke 3|Pelangi
            Maliq & D'Essentials|Kita Bikin Romantis|Dia|Untitled
            RAN|Dekat di Hati|Pandangan Pertama|Selamat Pagi
            Juicy Luicy|Tanpa Tergesa|Lampu Kuning|Tampar
            Raisa|Could It Be|Serba Salah|Jatuh Hati
            Rizky Febian|Kesempurnaan Cinta|Cuek|Makna Cinta
            Ardhito Pramono|Fine Today|Bitterlove|Sudah
            Vidi Aldiano|Nuansa Bening|Bila Ku Jatuh Cinta|Gadis Genit
        """
        "larut" -> """
            NIKI|Oceans & Engines|La La Lost You|High School in Jakarta|Take A Chance With Me
            SZA|Kill Bill|Saturn|The Weekend|Nobody Gets Me
            Daniel Caesar|Always|Let Me Go|We Find Love|Disillusioned
            Khalid|Better|Talk|Young Dumb & Broke
            Frank Ocean|Ivy|Thinkin Bout You|Self Control|Chanel
            Joji|Glimpse of Us|Sanctuary|Like You Do|Die For You
            Laufey|Valentine|Let You Break My Heart Again|Falling Behind
            Clairo|Bags|Pretty Girl|Amoeba
            Cigarettes After Sex|K.|Nothing's Gonna Hurt You Baby|Sweet
            Bruno Major|Easily|Places We Won't Walk|Old Fashioned
            H.E.R.|Focus|Damage|Hard Place
            Keshi|like i need u|beside you|UNDERSTAND
            The Weeknd|Call Out My Name|Out of Time|Die For You
        """
        "pulang" -> """
            Banda Neira|Yang Patah Tumbuh, Yang Hilang Berganti|Hujan di Mimpi|Di Atas Kapal Kertas
            Kunto Aji|Pilu Membiru|Saudade|Jakarta Jakarta
            Adhitia Sofyan|Adelaide Sky|Memilihmu|Blue Sky Collapse
            Fiersa Besari|Pelukku untuk Pelikmu|Garis Terdepan
            Nadin Amizah|Seperti Takdir Kita Yang Tulis
            Feby Putri|Halu|Usik|Cahaya
            Float|3 Hari untuk Selamanya
            Sal Priadi|Dari Planet Lain|Mesra-mesraannya kecil-kecilan dulu
            Payung Teduh|Rahasia|Tidurlah|Kucari Kamu
            Fourtwnty|Zona Nyaman|Segelas Berdua|Kita Pasti Tua
            Budi Doremi|Melukis Senja|Mesin Waktu|Tak Kan Hilang
            Letto|Sebelum Cahaya|Permintaan Hati
            Pusakata|Kehabisan Kata|Jalan Pulang
        """
        "riuh" -> """
            .Feast|Tarian Penghancur Raya|Dalam Hitungan|Politrik|Gelora
            Efek Rumah Kaca|Mosi Tidak Percaya|Kenakalan Remaja di Era Informatika|Biru|Jatuh Cinta Itu Biasa Saja
            Barasuara|Guna Manusia|Sendu Melagu|Pikiran dan Perjalanan
            Nidji|Hapus Aku|Biarlah|Disco Lazy Time
            Kotak|Tendangan dari Langit|Masih Cinta|Kecuali Kamu
            Jamrud|Selamat Ulang Tahun|Surti Tejo|Ningrat
            Padi|Mahadewi|Begitu Indah|Sesuatu Yang Tertunda
            Slank|Ku Tak Bisa|Balikin|Mawar Merah
            Andra & The Backbone|Main Hati|Dan Tidurlah|Lagi Dan Lagi
            Superman Is Dead|Kuat Kita Bersinar|Jika Kami Bersama|Bulan & Ksatria
            The Changcuters|Racun Dunia|Hijrah ke London|I Love U Bibeh
            Dewa 19|Arjuna|Kamulah Satu-Satunya|Cukup Siti Nurbaya
            Pee Wee Gaskins|Dari Mata Sang Garuda|Sebuah Rahasia|Di Balik Hari Esok
        """
        "fokus" -> """
            Ludovico Einaudi|Fly|I Giorni|Oltremare|Ascolta|Walk|Elegy for the Arctic|Night
            Yiruma|When the Love Falls|Wait There|Passing By|Chaconne|Indigo|Do You?
            Nils Frahm|My Friend the Forest|Because This Must Be|Them|Hammers|Our Own Roof
            Ólafur Arnalds|re:member|Only the Winds|Ljósið|Undan Hulu|Tomorrow's Song
            Max Richter|November|Infra 5|The Departure|Horizon Variations
            Dustin O'Halloran|Opus 23|Opus 55|Opus 37|An Ending, A Beginning
            Yann Tiersen|La Valse d'Amélie|Porz Goret|Sur le fil|Le Moulin|La Dispute
            Ryuichi Sakamoto|Merry Christmas Mr. Lawrence|Aqua|Bibo no Aozora|Rain|Energy Flow
            Joep Beving|Ab Ovo|Sleeping Lotus|Hanging D|The Light She Brings
        """
        "nostalgia" -> """
            Sheila On 7|Melompat Lebih Tinggi|Kita|J.A.P|Pria Kesepian
            Dewa 19|Aku Milikmu|Roman Picisan|Dua Sejoli|Risalah Hati|Lagu Cinta
            Peterpan|Ada Apa Denganmu|Bintang di Surga|Yang Terdalam|Topeng|Kukatakan Dengan Indah
            Padi|Semua Tak Sama|Menanti Sebuah Jawaban|Rapuh|Harmoni
            Ungu|Tercipta Untukku|Kekasih Gelapku|Cinta Dalam Hati|Seperti Yang Dulu
            Letto|Sebelum Cahaya|Sandaran Hati|Permintaan Hati
            Kerispatih|Mengenangmu|Tapi Bukan Aku|Demi Cinta
            Samsons|Naluri Lelaki|Bukan Diriku
            Ada Band|Manusia Bodoh|Karena Wanita|Yang Terbaik Bagimu
        """
        "dance" -> """
            Dua Lipa|Houdini|Dance The Night|New Rules|Break My Heart
            Daft Punk|Around the World|Harder, Better, Faster, Stronger|Digital Love|Instant Crush
            The Weeknd|Save Your Tears|In Your Eyes|Can't Feel My Face|Take My Breath
            Avicii|Hey Brother|Waiting For Love|Without You|The Days
            Calvin Harris|This Is What You Came For|How Deep Is Your Love|One Kiss|Outside
            David Guetta|Memories|Play Hard|I'm Good (Blue)|Without You
            Zedd|Clarity|Stay The Night|The Middle|Stay
            Clean Bandit|Rockabye|Symphony|Solo
            BTS|Butter|Permission to Dance|Boy With Luv
            Lady Gaga|Poker Face|Just Dance|Bad Romance|Rain On Me
            Rihanna|We Found Love|Only Girl (In The World)|Don't Stop The Music
        """
        "sunyi" -> """
            Bernadya|Kata Mereka Ini Berlebihan|Kini Mereka Tahu|Apa Mungkin|Lama-Lama|Kita Kubur Sampai Mati
            Mahalini|Bawa Dia Kembali|Mati-Matian|Bohongi Hati
            Lyodra|Tak Selalu Memiliki|Ego|Dibanding Dia
            Tiara Andini|Merasa Indah|Janji Setia|Maafkan Aku #TerlanjurMencinta|Tega
            Keisya Levronka|Hidup Tanpamu|Jadi Kekasihku Saja
            Judika|Aku Yang Tersakiti|Bagaimana Kalau Aku Tidak Baik-Baik Saja|Jikalau Kau Cinta|Putus atau Terus
            Tulus|Pamit|Diri
            Raisa|Usai Di Sini|Mantan Terindah|Terjebak Nostalgia
            Virgoun|Surat Cinta Untuk Starla|Saat Kau Telah Mengerti
            Fabio Asher|Rumah Singgah|Bertahan Terluka|Tanpa Rasa Bersalah
            Andmesh|Cinta Luar Biasa|Bisa Tanpamu|Jangan Rubah Takdirku
        """
        "mega" -> """
            Sabrina Carpenter|Espresso|Please Please Please|Taste
            Billie Eilish|BIRDS OF A FEATHER|WILDFLOWER|bad guy
            Taylor Swift|Cruel Summer|Anti-Hero|Blank Space|Style
            Bruno Mars|Just the Way You Are|Locked Out of Heaven|That's What I Like
            Lady Gaga|Die With A Smile|Abracadabra|Always Remember Us This Way
            ROSÉ|APT.|toxic till the end
            Harry Styles|As It Was|Adore You|Sign of the Times
            Ed Sheeran|Shape of You|Perfect|Photograph|Bad Habits
            Olivia Rodrigo|drivers license|vampire|good 4 u
            Miley Cyrus|Flowers|Wrecking Ball
            Ariana Grande|we can't be friends (wait for your love)|Into You|7 rings
            Adele|Easy On Me|Someone Like You|Rolling in the Deep
            Justin Bieber|Peaches|Sorry|Love Yourself
            Coldplay|Viva La Vida|Yellow|A Sky Full of Stars|Hymn for the Weekend
            Imagine Dragons|Believer|Thunder|Demons
            Benson Boone|Beautiful Things|In The Stars
            Chappell Roan|Good Luck, Babe!|Pink Pony Club
            Tate McRae|greedy|Sports car
            Hozier|Too Sweet|Take Me to Church
        """
        "viral" -> """
            Ghea Indrawari|Jiwa Yang Bersedih
            Nadhif Basalamah|penjaga hati|bergema sampai selamanya
            Sal Priadi|Gala bunga matahari|Dari Planet Lain
            GANGGA|Blue Jeans
            Aziz Hedra|Somebody's Pleasure
            Djo|End of Beginning
            Benson Boone|Beautiful Things
            Artemas|i like the way you kiss me
            Ruth B.|Dandelions
            Mitski|My Love Mine All Mine
            d4vd|Here With Me|Romantic Homicide
            JVKE|golden hour
            Arctic Monkeys|I Wanna Be Yours|505
            NIKI|Every Summertime|Take A Chance With Me
            Feby Putri|Runtuh
            Raim Laode|Komang
            Mahalini|Sial|Sisa Rasa
            Juicy Luicy|Sialan|Lampu Kuning
            Bernadya|Satu Bulan|Kata Mereka Ini Berlebihan|Untungnya, Hidup Harus Tetap Berjalan
            Yung Kai|blue
            Lady Gaga|Die With A Smile
            ROSÉ|APT.
            Jaz|Bersamamu
            Anggi Marito|Tak Segampang Itu
            Tulus|Hati-Hati di Jalan|Interaksi
            Nadin Amizah|Rayuan Perempuan Gila|Bertaut
            Idgitaf|Satu-Satu
            Laufey|From The Start
            Reality Club|Anything You Want
            Hindia|Cincin|Evaluasi
            FIFTY FIFTY|Cupid
            ILLIT|Magnetic
            NewJeans|OMG|Super Shy
            JENNIE|like JENNIE
            Tyla|Water
            Sabrina Carpenter|Espresso
            Doechii|Anxiety
            Lola Young|Messy
        """
        else -> return emptyList()
    }
    return credits.lineSequence().map(String::trim).filter(String::isNotEmpty).flatMap { row ->
        val fields = row.split('|')
        fields.drop(1).map { title -> Song(title, fields.first(), art) }
    }.toList()
}
