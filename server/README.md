# Statistik instalasi

Worker ini hanya menerima ID instalasi acak, jenis perangkat dan versi dari aplikasi yang ikut serta. Server menyimpan satu baris per hash ID dan memperbarui waktu terakhir memakai waktu server. Tidak ada daftar pengguna. Statistik merupakan perkiraan dari klien yang ikut serta. Klien yang dimodifikasi dapat mengirim aktivitas palsu.

Jalankan `node --test server/test.mjs` dengan Node.js 24 untuk menguji penyimpanan, kontrol akses dan masa retensi menggunakan SQLite di memori.

Untuk penerapan terpisah, gunakan Worker modul dengan titik masuk `worker.mjs`, modul pendamping `dashboard.mjs`, serta binding berikut.

| Binding | Konfigurasi |
| --- | --- |
| DB | D1 dengan skema `schema.sql` |
| ADMIN_SHA256 | Secret berisi nilai SHA-256 heksadesimal dari kunci acak 32 byte yang ditulis sebagai 64 karakter heksadesimal kecil tanpa spasi atau baris baru |
| LIMIT | Rate limiter, 60 permintaan per 60 detik |

Pasang pemicu Cron harian untuk membersihkan instalasi yang tidak aktif selama 30 hari. Jangan sertakan kunci admin di kode, APK, tautan, atau log. Ganti URL tujuan di `Statistics.kt` sebelum mendistribusikan build untuk server lain.
