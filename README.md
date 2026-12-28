![Brekay Music](docs/brand.png)

# Brekay Music

Pemutar musik dan podcast berbahasa Indonesia untuk **Android 8.0+**, **Android TV**, dan **Google TV**. Susun playlist pribadi, temukan Daily Mix baru setiap hari, lalu pilih untuk mendengarkan audio atau menonton video.

**[Lihat rilis terbaru](https://github.com/brekay7/BrekayMusic/releases/latest)** · [Catatan versi 0.15.6](RELEASE.md) · [Lisensi GPL-3.0-or-later](LICENSE)

![Tampilan Brekay Music di HP dan Android TV](docs/preview.jpg)

## Pilih APK untuk perangkatmu

| Perangkat | Unduh versi 0.15.6 | Navigasi |
| --- | --- | --- |
| HP dan tablet Android | [Brekay-Music-HP-0.15.6.apk](https://github.com/brekay7/BrekayMusic/releases/download/v0.15.6/Brekay-Music-HP-0.15.6.apk) | Sentuh dan geser |
| Android TV dan Google TV | [Brekay-Music-TV-0.15.6.apk](https://github.com/brekay7/BrekayMusic/releases/download/v0.15.6/Brekay-Music-TV-0.15.6.apk) | Tombol arah, OK, Kembali, dan tombol media |

Unduh satu APK sesuai perangkat. Untuk TV, salin berkas melalui USB atau transfer file. Buka APK melalui pengelola berkas, lalu pilih **Instal**. Jika Android meminta izin memasang aplikasi, berikan hanya kepada pengelola berkas yang digunakan dan cabut lagi setelah instalasi.

**Sudah memakai 0.15.5?** Pasang APK yang sesuai langsung di atas versi lama agar koleksi dan unduhan tetap ada. Kedua varian memakai ID aplikasi yang sama, `id.brekay.music`, sehingga hanya satu varian yang bisa terpasang di setiap perangkat.

Mulai versi 0.13.0, Brekay memeriksa [GitHub Releases](https://github.com/brekay7/BrekayMusic/releases) saat aplikasi dibuka atau kembali aktif, paling sering sekali dalam 24 jam. Jika tersedia versi baru, aplikasi menawarkan APK sesuai perangkat. Android tetap meminta konfirmasi pemasangan. Di **Pengaturan → Pembaruan otomatis**, lihat versi yang terpasang, aktifkan atau matikan pemeriksaan otomatis, atau pilih **Periksa sekarang**. Saat pembaruan tersedia, pilih **Lihat pembaruan** untuk memeriksa nomor versi dan ukuran unduhan. Aplikasi menampilkan progres lalu memverifikasi APK sebelum membuka pemasang Android.

## Jelajahi Brekay

- **Beranda** menyajikan rekomendasi dari riwayat dan favorit, Daily Mix 1–6, Lagi Viral, Mega Hit Mix, Hot Hits Indonesia, serta **Jawa Viral**. Pilih **Ganti lagu** untuk memperbarui rekomendasi tanpa mengubah mix, tangga lagu, atau suasana yang dipilih. Jawa Viral mengurutkan hasil pencarian YouTube selama 30 hari terakhir berdasarkan penayangan dan usia unggahan. Brekay menyimpan hasil selama enam jam dan melengkapi daftar dengan kurasi jika hasil kurang dari 50 lagu. Tiap Daily Mix berisi 50 lagu. Mix yang disimpan di Koleksi mengikuti pergantian hari di perangkat.
- **Cari** menemukan lagu, artis, playlist publik, dan episode podcast. Saat kolom pencarian kosong, gunakan filter Harian, Populer, atau Suasana untuk menjelajahi mix. Buka nama artis di pemutar untuk melihat lagu lainnya.
- **Podcast** menampilkan episode YouTube Indonesia. Pilih **Lagi ramai**, Komedi, Horor, Isu terkini, Bisnis, Olahraga, Teknologi, atau Kesehatan. Brekay mengurutkan hasil pencarian berdasarkan jumlah penayangan dan usia unggahan. Ini perkiraan popularitas yang dihitung aplikasi. Pilih **Tonton** untuk video atau **Dengarkan** untuk audio. Tekan nama kanal di pemutar untuk membuka video lainnya dari kanal yang sama.
- **Koleksi** menyimpan playlist buatanmu, favorit, dan unduhan. **Unduh semua** mengambil isi playlist saat itu. Perubahan Daily Mix berikutnya tidak memicu unduhan otomatis.
- **Pemutar** menyediakan video di area sampul, lirik tersinkron jika tersedia, antrean yang bisa disusun ulang, dan rekomendasi lagu serupa. Di Pengaturan tersedia equalizer enam pita, kualitas audio hingga Very High, gapless, durasi fade, serta opsi melewati bagian hening.

### Kontrol video

Ketuk sampul lagu atau ikon **Video**. Di TV, sorot sampul dan tekan **OK**. Pilih **Tonton** untuk membuka video podcast. Jika lagu atau podcast sedang diputar, Brekay mempertahankan audio yang sama saat membuka video, mengganti kualitas, dan kembali ke sampul. Jika gambar tertinggal, Brekay menyesuaikan posisi video tanpa mengulang suara. Kontrol media Android tetap mengendalikan pemutaran.

**Sinkronisasi di latar belakang.** Begitu lagu mulai diputar, Brekay mencari klip dan mencocokkan pola suaranya dengan lagu. Proses ini juga berjalan saat kamu meninggalkan layar pemutar. Jika intro video lebih panjang 8 detik, misalnya, detik ke-30 lagu berpasangan dengan detik ke-38 klip. Gambar dan takarir mengikuti waktu klip. Bilah pemutar tetap mengikuti lagu.

**Video siap lebih cepat.** Setelah audio punya cukup cadangan, Brekay mulai menyimpan beberapa detik video di RAM. Selama aplikasi terlihat, potongan ini mengikuti posisi lagu dan selisih waktu intro. Saat kamu mengetuk sampul, pemutar bisa membaca bagian yang sudah siap dari RAM sambil audio terus berjalan. Jika kamu mengetuk terlalu awal, melompat ke bagian lain, atau mencapai batas pemuatan awal, gambar mungkin masih perlu dimuat dari jaringan.

Brekay menyimpan hingga 2 MiB data video terkompresi, atau 1 MiB pada perangkat yang ditandai Android sebagai perangkat dengan RAM rendah. Dekoder video baru bekerja saat video dibuka. Saat layar mati, Brekay menunda pengambilan potongan berikutnya. Berganti lagu membatalkan persiapan sebelumnya dan mengosongkan penampung video.

**Kuota.** Persiapan dapat memakai data meski video tidak dibuka. Per lagu, Brekay membatasi pembacaan awal video hingga 2 MiB pada jaringan berkuota dan 6 MiB pada jaringan lainnya. Batas ini di luar data untuk pencocokan suara dan pemutaran biasa. Aktifkan **Hemat data** untuk menunda pencocokan dan pemuatan video sampai kamu membuka video.

Brekay melewati persiapan untuk podcast dan berkas lokal. Pencocokan suara berlangsung di memori tanpa akses mikrofon. Hanya selisih waktu untuk pasangan lagu dan klip yang disimpan di perangkat.

Untuk mengatur sendiri, buka **Setelan video → Sinkronisasi video** saat beralih dari lagu ke klip berbeda. Jika gambar terlambat, tekan **+**. Jika gambar terlalu cepat, tekan **−**. Geser 0,1 atau 1 detik setiap kali menekan tombol. Pilih **Cocokkan otomatis** untuk menghapus penyesuaian manual dan mencoba lagi. Menu ini tidak diperlukan saat video dan audio berasal dari unggahan yang sama.

Ketuk video untuk memunculkan kontrol. Tekan roda gigi **Setelan video** untuk memilih kualitas, kecepatan, atau bahasa takarir.

| Tindakan | HP | TV |
| --- | --- | --- |
| Putar atau jeda | Tekan tombol tengah | Gunakan tombol media atau OK pada kontrol putar |
| Mundur atau maju 10 detik | Ketuk dua kali sisi kiri atau kanan video, atau tekan ikon panah 10 | Pilih ikon panah 10 atau tekan ← atau → saat kontrol layar penuh tersembunyi |
| Perlambat atau percepat | Buka **Kecepatan video** atau ketuk dua kali ikon panah 10 | Buka **Kecepatan video** atau tekan ↓ atau ↑ saat kontrol layar penuh tersembunyi |
| Ganti kualitas | Pilih **Kualitas video** | Pilih **Kualitas video**, lalu tekan OK pada resolusi yang diinginkan |
| Tampilkan atau sembunyikan takarir | Ketuk **CC** | Sorot **CC** lalu tekan OK |
| Perbesar atau perkecil | Tekan ikon layar penuh atau gunakan Kembali | Pilih ikon layar penuh atau gunakan Kembali |
| Lanjutkan dengan suara saja | Tekan ikon headphone atau **Sampul** | Pilih ikon headphone atau **Sampul** |

Brekay menampilkan takarir secara bawaan jika tersedia, termasuk takarir otomatis dari YouTube. Bahasa Indonesia diprioritaskan. Pilihan untuk mengaktifkan atau mematikan **CC** tersimpan di perangkat. Sebagian unggahan tidak menyediakan takarir. Kualitas mengikuti format yang tersedia hingga 1080p. Hemat data memprioritaskan 360p. Kecepatan video bisa diatur dari 0,5× hingga 2×. Berkas audio lokal tidak memiliki mode video.

### Picture-in-Picture dan audio latar belakang

Saat video musik atau podcast sudah berjalan, tekan **Home** atau usap ke layar utama. Android akan menampilkan video dalam jendela kecil jika perangkat mendukung **Picture-in-Picture (PiP)** dan izinnya aktif. Ketuk jendela untuk menjeda, melanjutkan, atau kembali ke aplikasi. Android mengatur posisi dan ukuran jendela. Dukungan pada TV bergantung pada perangkat dan jenis konten yang diizinkan sistem.

Saat layar dikunci, video masih dimuat, atau PiP tidak diizinkan, Brekay melanjutkan audio dari posisi terakhir. Kontrol media Android tetap bisa dipakai. Jika kamu menekan jeda sebelumnya, audio tetap dijeda. Menyapu aplikasi dari daftar terbaru mempertahankan sesi audio yang aktif. **Paksa berhenti** dari pengaturan Android menghentikan pemutaran.

Di **Antrean** TV, sorot ikon pindah pada lagu, tekan **OK**, tentukan posisi dengan ↑ atau ↓, lalu tekan **OK** lagi. Tekan **Kembali** untuk membatalkan. Di equalizer, ↑ dan ↓ memilih frekuensi, sedangkan ← dan → mengubah level sebesar 1 dB.

## Jika ada kendala

| Gejala | Langkah yang bisa dicoba |
| --- | --- |
| Sampul kosong atau satu lagu gagal diputar | Pilih **Coba lagi**. Jika rekaman tidak tersedia, cari judul dan artis untuk memilih versi lain. |
| Gambar kurang sinkron | Coba **Cocokkan otomatis** saat bagian lagu yang khas terdengar. Jika klip memakai rekaman lain atau memiliki sisipan di tengah, sesuaikan posisi secara manual. |
| Video gagal dibuka | Tekan **Coba lagi** atau pilih **Dengarkan**. Format atau izin putar dapat berbeda antarvideo. |
| Jendela kecil tidak muncul saat menekan Home | Pastikan gambar sudah tampil dan video sedang diputar. Buka **Pengaturan Android → Aplikasi → Akses aplikasi khusus → Picture-in-Picture → Brekay Music** dan aktifkan izinnya jika tersedia. |
| Audio berhenti ketika layar terkunci | Periksa izin aktivitas latar belakang dan pembatasan baterai untuk Brekay Music di pengaturan perangkat. |
| Daftar podcast kosong | Periksa koneksi dan pilih genre lain. Saat Hemat data aktif, tekan **Muat podcast** untuk mengambil episode baru. |
| Pembaruan ditolak Android | Pastikan APK sesuai perangkat dan berasal dari penanda tangan yang sama. Menghapus aplikasi juga menghapus data lokal. |

## Privasi dan sumber

Brekay tidak memerlukan login. **Bagikan statistik aktivitas** di Pengaturan aktif secara bawaan sejak 0.15.0. Pemberitahuan pertama menyediakan tombol **Matikan** sebelum pengiriman. Versi 0.14.0 belum membedakan pengaturan awal dari pilihan nonaktif. Periksa kembali pengaturan setelah memperbarui aplikasi. Mulai versi ini, pilihan nonaktif disimpan. Saat aktif, aplikasi mengirim ID instalasi acak, jenis perangkat HP/TV, dan versi aplikasi setiap lima menit selama aplikasi tampil. Layanan statistik hanya menyimpan hash ID, jenis perangkat, versi, dan waktu aktif terakhir. Data dihapus melalui pembersihan harian setelah 30 hari tidak aktif. Menonaktifkan opsi ini menghentikan pengiriman dan menghapus ID lokal. Dashboard menampilkan jumlah instalasi aktif tanpa identitas pengguna.

Riwayat, favorit, playlist, dan unduhan tersimpan di perangkat masing-masing tanpa sinkronisasi antarperangkat. Permintaan pencarian, media, gambar, lirik, dan pemeriksaan versi dapat mengirimkan alamat IP serta data permintaan kepada penyedia terkait.

Aplikasi memakai YouTube dan YouTube Music untuk media, Apple Music untuk tangga lagu dan metadata, serta LRCLIB dan lyrics.ovh untuk lirik. Akses dapat berubah sesuai wilayah, jaringan, ketentuan layanan, dan izin pemilik konten. Gunakan unduhan hanya untuk konten yang boleh kamu simpan. Lihat [Ketentuan YouTube](https://www.youtube.com/t/terms).

## Membangun dan menguji

Siapkan JDK 17, Android SDK Platform 35, Build Tools 35.0.0, dan `ANDROID_HOME`. Gradle Wrapper memakai Gradle 8.11.1. Build pertama memerlukan akses ke Google Maven, Maven Central, Gradle, dan JitPack.

```sh
./gradlew :app:testPhoneDebugUnitTest :app:testTvDebugUnitTest :app:lintPhoneDebug :app:lintTvDebug
./gradlew :app:assemblePhonePersonal :app:assembleTvPersonal
```

APK hasil build berada di `app/build/outputs/apk/phone/personal/` dan `app/build/outputs/apk/tv/personal/`. Varian `personal` memakai R8 dan kunci debug lokal. Kunci penandatanganan rilis tidak disertakan. Android hanya menerima pembaruan dengan tanda tangan yang sesuai.

Tes otomatis memakai data lokal dan simulasi Android melalui Robolectric. Pemutaran daring, kualitas koneksi, dan perilaku remote pada perangkat fisik perlu diperiksa secara terpisah.

## Lisensi dan kredit

Brekay Music dibuat oleh **Zaim Azmi**. Kode tersedia di bawah [GPL-3.0-or-later](LICENSE). Lihat [kredit komponen](notices/Credits.txt) dan [kredit foto](notices/Photos.md). Foto mix merupakan ilustrasi suasana. Brekay Music tidak berafiliasi dengan YouTube, Google, Apple, atau Spotify.
