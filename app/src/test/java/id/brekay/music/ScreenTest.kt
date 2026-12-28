package id.brekay.music

import android.graphics.Bitmap
import androidx.activity.ComponentActivity
import androidx.core.view.drawToBitmap
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.media3.exoplayer.ExoPlayer
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w412dp-h892dp-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ScreenTest {
    @get:Rule val ui = createAndroidComposeRule<ComponentActivity>()
    private val source = object : MusicSource {
        override fun searchPlaylists(query: String) = emptyList<Playlist>()
        override suspend fun playlistSongs(id: String) = emptyList<Song>()
        override fun search(query: String) = mixes.first().songs.filter { it.artist.contains(query, true) }
        override fun audioStreams(song: Song) = error("No external media in UI tests")
    }

    private fun capture(name: String) {
        val dir = File("build/screens").apply { mkdirs() }
        val image = ui.runOnIdle { ui.activity.findViewById<android.view.View>(android.R.id.content).drawToBitmap() }
        File(dir, "$name.png").outputStream().use { image.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    @Test
    @Config(sdk = [34], qualifiers = "w320dp-h640dp-xhdpi")
    fun searchRecoversOnSmallScreen() {
        val ctx = ApplicationProvider.getApplicationContext<BrekayApp>()
        var calls = 0
        val flaky = object : MusicSource by source {
            override fun search(query: String): List<Song> {
                if (++calls == 1) throw java.io.IOException("Offline")
                return source.search(query)
            }
        }
        val search = SongSearch(flaky)
        val library = Library(ctx)
        val playback = Playback()
        ui.setContent { BrekayScreen(library, playback, search) }
        ui.onNodeWithText("Cari").performClick()
        ui.onNode(hasSetTextAction()).performTextInput("Hindia")
        ui.waitUntil(6000) { search.failed }
        ui.onNodeWithText("Coba lagi").assertIsDisplayed().performClick()
        ui.waitUntil(6000) { search.songs.isNotEmpty() }
        ui.onNodeWithText("Evaluasi").assertIsDisplayed()
        ui.onNodeWithContentDescription("Bersihkan").performClick()
        ui.onNodeWithText("Jelajahi mix").assertIsDisplayed()
    }

    @Test fun discoverPlaylistsAndAudioFeatures() {
        val ctx = ApplicationProvider.getApplicationContext<BrekayApp>()
        val library = Library(ctx)
        val playback = Playback()
        val catalog = object : MusicSource by source {
            override fun searchPlaylists(query: String) = listOf(
                Playlist("PL-a", "Hindia dan teman", "Indie Jakarta", "indie", 6),
                Playlist("PL-b", "Sepulang kerja", "Ruang Sore", "pulang", 12),
                Playlist("PL-c", "Nusantara", "Musik Nusantara", "riuh", 32))
            override suspend fun playlistSongs(id: String) = mixes.first().songs
        }
        val search = SongSearch(catalog)
        ui.setContent { BrekayScreen(library, playback, search) }
        ui.onNodeWithText("Cari").performClick()
        ui.onNode(hasSetTextAction()).performTextInput("Hindia")
        ui.waitUntil(6000) { !search.busy }
        ui.onNodeWithText("Hindia dan teman").assertIsDisplayed()
        ui.onNodeWithText("Evaluasi").assertIsDisplayed()
        capture("Pencarian")
        ui.onNodeWithText("Playlist").performClick()
        ui.onNodeWithText("Evaluasi").assertDoesNotExist()
        ui.onNodeWithText("Nusantara").assertIsDisplayed()
        ui.onNodeWithText("Hindia dan teman").performClick()
        ui.waitUntil(6000) { ui.onAllNodesWithText("Putar semua").fetchSemanticsNodes().isNotEmpty() }
        ui.onNodeWithText("Evaluasi").assertIsDisplayed()
        ui.onNodeWithText("Unduh semua").assertIsDisplayed()
        ui.onNodeWithText("Simpan").performClick()
        ui.onNodeWithText("Tersimpan").assertIsDisplayed()
        ui.onNodeWithContentDescription("Kembali").performClick()
        ui.onNodeWithText("Koleksi").performClick()
        ui.onNodeWithText("lossless", substring = true, ignoreCase = true).assertDoesNotExist()
        ui.onNodeWithText("Playlist").performClick()
        ui.onNodeWithText("Hindia dan teman").assertIsDisplayed()
        ui.onNodeWithText("Hindia dan teman").performClick()
        ui.onNodeWithText("Evaluasi").assertIsDisplayed()
        ui.onNodeWithContentDescription("Kembali").performClick()
        ui.onNodeWithText("Login dengan Google").assertDoesNotExist()
        ui.onNodeWithText("Offline").performClick()
        ui.onNodeWithText("Belum ada unduhan").assertIsDisplayed()
        ui.onNodeWithText("Beranda").performClick()
        ui.onNodeWithContentDescription("Pengaturan").performClick()
        ui.onNodeWithText("lossless", substring = true, ignoreCase = true).assertDoesNotExist()
        ui.onNodeWithText("update", substring = true, ignoreCase = true).assertDoesNotExist()
        ui.onNodeWithText("URL HTTPS versi.json").assertDoesNotExist()
        ui.onNodeWithText("made by Zaim Azmi").performScrollTo().assertIsDisplayed()
        ui.onNodeWithText("Akun Google & playlist").assertDoesNotExist()
        capture("Pengaturan")
        ui.onNodeWithText("Lewati bagian hening").performScrollTo().performClick()
        ui.runOnIdle { assertFalse(Library(ctx).skipSilence) }
        ui.onNodeWithContentDescription("Hubungi Zaim Azmi di WhatsApp").performScrollTo().performClick()
        ui.runOnIdle {
            val intent = org.robolectric.Shadows.shadowOf(ui.activity as android.app.Activity).nextStartedActivity
            assertEquals(android.content.Intent.ACTION_VIEW, intent.action)
            assertEquals("https://wa.me/62895364877049", intent.dataString)
        }
        ui.onNodeWithText("Gapless").performScrollTo().performClick()
        ui.runOnIdle { assertFalse(library.gapless) }
    }

    @Test fun personalCardOpensAStableList() {
        val library = Library(ApplicationProvider.getApplicationContext<BrekayApp>())
        val song = mixes[1].songs[1]
        library.played(song)
        library.played(song)
        library.played(mixes[3].songs.first())
        library.toggle(mixes[0].songs.first())
        val playback = Playback()
        val search = SongSearch(source)
        ui.setContent { BrekayScreen(library, playback, search) }
        ui.onNodeWithText("Tren Indonesia").assertDoesNotExist()
        ui.onNodeWithText("Mix untukmu").assertIsDisplayed()
        ui.onNodeWithText("Rekomendasi").assertIsDisplayed()
        val first = search.feed.order("Semua")
        val rotation = search.feed.recommendationRound
        ui.onNodeWithContentDescription("Segarkan rekomendasi").performClick()
        ui.runOnIdle {
            assertEquals(first, search.feed.order("Semua"))
            assertEquals(rotation + 1, search.feed.recommendationRound)
        }
        capture("Personal")
        ui.onNodeWithText("Mix untukmu").performClick()
        ui.onNodeWithText("Monokrom").assertIsDisplayed()
        ui.onNodeWithText("Evaluasi").assertIsDisplayed()
        ui.runOnIdle { library.clearHistory() }
        ui.onNodeWithText("Monokrom").assertIsDisplayed()
        ui.onNodeWithContentDescription("Kembali").performClick()
        ui.onNodeWithText("Mix untukmu").assertIsDisplayed()
    }

    @Test fun lyricsFromPlayerHighlightSeekAndChangeSong() {
        val ctx = ApplicationProvider.getApplicationContext<BrekayApp>()
        val playback = Playback()
        val library = Library(ctx)
        val song = Song("Jendela Pagi", "Brekay", "pop", seconds = 203)
        val next = Song("Kabut Tipis", "Brekay", "indie", seconds = 190)
        val player = ui.runOnIdle {
            ExoPlayer.Builder(ctx).setUsePlatformDiagnostics(false).build().apply {
                setMediaItems(listOf(song.mediaItem(), next.mediaItem()), 0, 47_000L)
                playback.bind(this)
            }
        }
        val lines = parseLyrics("""
            [00:08.00]Lampu kota memudar
            [00:16.00]Kopi di meja mendingin
            [00:24.00]Ada kabar dari utara
            [00:32.00]Dibawa embun di kaca
            [00:40.00]Kau buka jendela
            [00:46.00]Pagi pun bernyanyi
            [00:52.00]Di sela tirai biru
            [00:58.00]Kudengar langkahmu
            [01:04.00]Di lantai kayu
            [01:10.00]Seirama detak waktu
            [01:16.00]Kota kembali berlari
            [01:22.00]Kita masih di sini
            [01:28.00]Menunggu matahari
            [01:34.00]Tepat di depan pintu
        """.trimIndent(), "")
        try {
            ui.setContent {
                FullPlayer(playback, library, {}, {}) { track, _ ->
                    if (track == song) lines else parseLyrics("", "Hujan tipis")
                }
            }
            ui.onNodeWithText("Lirik").assertIsDisplayed().performClick()
            ui.onNodeWithText("Pagi pun bernyanyi").assertIsDisplayed().assertIsSelected()
            capture("Lirik")
            ui.onNodeWithText("Di sela tirai biru").performClick()
            ui.runOnIdle { assertEquals(52_000L, player.currentPosition) }
            ui.onNodeWithText("Di sela tirai biru").assertIsSelected()
            ui.runOnIdle { playback.seek(94_000L) }
            ui.onNodeWithText("Tepat di depan pintu").assertIsDisplayed().assertIsSelected()
            ui.runOnIdle { player.seekTo(1, 0) }
            ui.onNodeWithText("Hujan tipis").assertIsDisplayed()
            ui.onNodeWithText("Lirik tanpa sinkronisasi").assertIsDisplayed()
            ui.onNodeWithText("Pagi pun bernyanyi").assertDoesNotExist()
            ui.onNodeWithContentDescription("Tutup lirik").performClick()
            ui.onNodeWithText("SEDANG DIPUTAR").assertIsDisplayed()
        } finally {
            ui.runOnIdle { playback.unbind(); player.release() }
        }
    }

    @Test fun savedDailyMixAutomaticallyRefreshesOnOpeningApp() {
        val ctx = ApplicationProvider.getApplicationContext<BrekayApp>()
        val library = ctx.library
        library.saveData(true)
        val day = java.time.LocalDate.now().toEpochDay()
        val old = dailyMixes(emptyList(), day - 1)
        old.reversed().forEach { library.shelf.save(it.playlist(day - 1).copy(mixDay = null)) }
        val search = SongSearch(source)
        val playback = Playback()
        ui.setContent { BrekayScreen(library, playback, search) }
        ui.waitUntil(8000) { ui.runOnIdle { library.shelf.lists.all { it.mixDay == day } } }
        ui.onNodeWithText("Koleksi").performClick()
        ui.onNodeWithText("Playlist").performClick()
        ui.onAllNodesWithText("Diperbarui setiap hari").assertCountEquals(6)
        ui.onNodeWithText("Daily Mix 6").assertIsDisplayed()
        val start = System.nanoTime()
        ui.waitUntil(4000) { System.nanoTime() - start > 400_000_000L }
        capture("Harian")
        ui.onNodeWithText("Daily Mix 1").performClick()
        ui.onNodeWithText("Tersimpan").assertIsDisplayed()
        ui.onNodeWithText("Unduh semua").assertIsDisplayed()
        ui.onNodeWithText("Perbarui").assertDoesNotExist()
        ui.runOnIdle {
            val today = Library(ctx).shelf.lists.first()
            assertEquals(dailyMixes(emptyList(), day).first().songs, today.songs)
            assertNotEquals(old.first().songs, today.songs)
            assertTrue(ctx.transfers.states.isEmpty())
        }
    }

    @Test fun oneTapDownloadsWholePlaylistAndCanCancelAndResume() {
        val ctx = ApplicationProvider.getApplicationContext<BrekayApp>()
        val library = ctx.library
        val mix = dailyMixes(emptyList(), 22).first().playlist(22)
        library.shelf.save(mix)
        val gate = java.util.concurrent.CountDownLatch(1)
        val count = java.util.concurrent.atomic.AtomicInteger()
        val payload = javaClass.getResource("/tone.wav")!!.readBytes()
        val manager = Transfers(library, ctx.resolver) {
            if (count.incrementAndGet() > 17) check(gate.await(45, java.util.concurrent.TimeUnit.SECONDS))
            androidx.media3.datasource.ByteArrayDataSource(payload)
        }
        val actions = SongActions(library, Playback()) {}
        ui.setContent {
            Box(Modifier.fillMaxSize().brekayBackground()) {
                LocalPlaylist(mix, actions, {}, true, manager)
            }
        }
        ui.onNodeWithText("Unduh semua").assertIsDisplayed()
        val start = System.nanoTime()
        ui.waitUntil(4000) { System.nanoTime() - start > 400_000_000L }
        capture("UnduhSemua")
        ui.onNodeWithText("Unduh semua").performClick()
        ui.waitUntil(25000) { ui.runOnIdle { library.downloaded.size == 17 } }
        ui.onNodeWithText("17 dari 50 tersimpan").assertIsDisplayed()
        capture("Progres")
        ui.onNodeWithText("Batalkan").performClick()
        gate.countDown()
        ui.waitUntil(6000) { ui.runOnIdle { manager.states.isEmpty() } }
        ui.onNodeWithText("Unduh sisa 33 lagu").performClick()
        ui.waitUntil(35000) { ui.runOnIdle { manager.batches.isEmpty() } }
        ui.onNodeWithText("Semua 50 lagu tersedia offline").assertIsDisplayed()
        ui.runOnIdle { assertEquals(50, Library(ctx).downloaded.size) }
    }

    @Test fun monitorAndCancelFromOfflineTab() {
        val ctx = ApplicationProvider.getApplicationContext<BrekayApp>()
        val manager = ctx.transfers
        val first = mixes[1].songs.first()
        val second = mixes.first().songs[3]
        manager.states[first.key] = Transfer(first, 3_100_000, 5_000_000)
        manager.states[second.key] = Transfer(second, 1_300_000)
        val playback = Playback()
        val search = SongSearch(source)
        ui.setContent { BrekayScreen(ctx.library, playback, search) }
        ui.onNodeWithText("Koleksi").performClick()
        ui.onNodeWithText("Offline").performClick()
        ui.onNodeWithText("62%", substring = true).assertIsDisplayed()
        ui.onNodeWithText("MB diunduh", substring = true).assertIsDisplayed()
        capture("Unduhan")
        ui.onAllNodesWithContentDescription("Batalkan unduhan").onFirst().performClick()
        ui.runOnIdle { assertEquals(1, manager.states.size) }
        ui.onNodeWithContentDescription("Batalkan unduhan").performClick()
        ui.onNodeWithText("Belum ada unduhan").assertIsDisplayed()
    }

    @Test fun swipeCoverStartsNextSongAndBack() {
        val ctx = ApplicationProvider.getApplicationContext<BrekayApp>()
        val playback = Playback()
        val library = Library(ctx)
        val engine = ui.runOnIdle {
            ExoPlayer.Builder(ctx).setUsePlatformDiagnostics(false).build().apply {
                setMediaItems(mixes.first().songs.map(Song::mediaItem))
            }
        }
        val player = object : androidx.media3.common.ForwardingPlayer(engine) {
            override fun prepare() {}
            override fun play() {}
        }
        ui.runOnIdle { playback.bind(player) }
        try {
            ui.setContent { FullPlayer(playback, library, {}, {}) }
            ui.onNodeWithContentDescription("Balik sampul untuk video").performTouchInput { swipeLeft() }
            ui.runOnIdle { assertEquals(1, playback.index); playback.seek(12_000L) }
            ui.onNodeWithContentDescription("Balik sampul untuk video").performTouchInput { swipeRight() }
            ui.runOnIdle {
                assertEquals(0, playback.index)
                playback.playRadio(mixes.first().songs.first())
            }
            // Media3 publishes a timeline change through its listener on the next looper turn.
            ui.runOnIdle {
                val first = mixes.first().songs.first()
                assertEquals(first, playback.queue.first())
                assertEquals(relatedQueue(first, emptyList(), null), playback.queue.drop(1))
                assertTrue(playback.queue.size > 1)
                assertEquals(first.title, playback.radioTitle)
                playback.play(mixes[1].songs, 3)
            }
            ui.runOnIdle {
                assertNull(playback.radioTitle)
                assertEquals(mixes[1].songs, playback.queue)
                assertEquals(3, playback.index)
            }
        } finally {
            ui.runOnIdle { playback.unbind(); engine.release() }
        }
    }

    @Test fun reorderQueueByDragging() {
        val ctx = ApplicationProvider.getApplicationContext<BrekayApp>()
        val playback = Playback()
        val songs = mixes.first().songs
        val player = ui.runOnIdle {
            ExoPlayer.Builder(ctx).setUsePlatformDiagnostics(false).build().apply {
                setMediaItems(songs.map(Song::mediaItem), 0, 38_000)
                playback.bind(this)
            }
        }
        try {
            ui.setContent { QueueList(playback, {}) }
            val distance = ui.activity.resources.displayMetrics.density * 136
            ui.onNodeWithContentDescription("Geser Evaluasi", useUnmergedTree = true).performTouchInput {
                swipe(center, center + androidx.compose.ui.geometry.Offset(0f, distance), durationMillis = 380)
            }
            ui.runOnIdle {
                assertEquals(songs[0], playback.queue[2])
                assertEquals(songs[0], playback.song)
                assertEquals(38_000L, player.currentPosition)
            }
        } finally {
            ui.runOnIdle { playback.unbind(); player.release() }
        }
    }

    @Test fun swipeTabsAndSetAudioPreferences() {
        val ctx = ApplicationProvider.getApplicationContext<BrekayApp>()
        val playback = Playback()
        val search = SongSearch(source)
        val library = Library(ctx)
        ui.setContent { BrekayScreen(library, playback, search) }
        ui.onNodeWithText("Rekomendasi").performTouchInput { swipeLeft() }
        ui.onNodeWithText("Jelajahi mix").assertIsDisplayed()
        ui.onNodeWithText("Jelajahi mix").performTouchInput { swipeRight() }
        ui.onNodeWithContentDescription("Pengaturan").performClick()
        ui.onNodeWithText("Kualitas audio").performClick()
        ui.onNodeWithText("Normal").performClick()
        ui.runOnIdle { assertEquals(AudioQuality.NORMAL, Library(ctx).quality) }
        ui.onNodeWithText("Kualitas audio").performClick()
        ui.onNodeWithText("Very High").performClick()
        ui.onNodeWithText("Fade in & fade out").performClick()
        ui.onNodeWithText("2 detik").performClick()
        ui.runOnIdle {
            assertEquals(2000, Library(ctx).fadeMs)
            assertEquals(AudioQuality.VERY_HIGH, Library(ctx).quality)
        }
        capture("Kualitas")
    }

    @Test
    @Config(sdk = [34], qualifiers = "w320dp-h640dp-xhdpi")
    fun smallCoverKeepsVideoWhenSkippingAndRestoresDiscOnReturn() {
        val ctx = ApplicationProvider.getApplicationContext<BrekayApp>()
        val playback = Playback()
        val library = Library(ctx)
        val player = ui.runOnIdle {
            ExoPlayer.Builder(ctx).setUsePlatformDiagnostics(false).build().apply {
                setMediaItems(mixes.first().songs.map(Song::mediaItem))
                playback.bind(this)
            }
        }
        try {
            ui.setContent { FullPlayer(playback, library, {}, {}, loadVideo = { emptyList() }) }
            ui.onNodeWithContentDescription("Putar sampul").performClick()
            ui.onNodeWithContentDescription("Sampul persegi").assertIsDisplayed()
            ui.onNodeWithContentDescription("Balik sampul untuk video").performClick()
            ui.waitUntil(12000) { ui.onAllNodesWithText("Coba lagi").fetchSemanticsNodes().isNotEmpty() }
            ui.onNodeWithText("FAKTA LAGU").assertDoesNotExist()
            ui.onNodeWithText("Video belum bisa diputar").assertIsDisplayed()
            ui.onNodeWithText("Evaluasi").assertIsDisplayed()
            ui.onNodeWithText("Sampul").assertIsDisplayed()
            ui.onNodeWithContentDescription("Berikutnya").assertIsDisplayed()
            ui.runOnIdle {
                assertFalse(player.playWhenReady)
                assertEquals(playback.song?.key, playback.videoKey)
            }
            ui.onNodeWithContentDescription("Berikutnya").performClick()
            ui.waitUntil(12000) { ui.onAllNodesWithText("Coba lagi").fetchSemanticsNodes().isNotEmpty() }
            ui.onNodeWithText("Nina").assertIsDisplayed()
            ui.runOnIdle {
                assertEquals(1, playback.index)
                assertEquals(playback.song?.key, playback.videoKey)
                assertFalse(player.playWhenReady)
            }
            ui.onNodeWithText("Sampul").performClick()
            ui.runOnIdle { assertNull(playback.videoKey) }
            ui.onNodeWithContentDescription("Sampul persegi").assertIsDisplayed()
            ui.onNodeWithText("Video").performClick()
            ui.waitUntil(12000) { ui.onAllNodesWithText("Coba lagi").fetchSemanticsNodes().isNotEmpty() }
            ui.onNodeWithText("Nina").assertIsDisplayed()
            ui.onNodeWithText("Sampul").performClick()
            ui.onNodeWithContentDescription("Putar video di sampul").assertIsDisplayed()
            ui.runOnIdle { assertNull(playback.videoKey) }
        } finally {
            ui.runOnIdle { playback.unbind(); player.release() }
        }
    }

    @Test
    @Config(sdk = [34], qualifiers = "w360dp-h740dp-xhdpi")
    fun leavingAnEpisodeDuringVideoLoadingKeepsTheAudioSession() {
        val ctx = ApplicationProvider.getApplicationContext<BrekayApp>()
        val playback = Playback()
        val song = Song("Ruang Cerita", "Studio Brekay", "pop", "invalid", 3600L, podcast = true)
        val local = androidx.media3.datasource.DataSource.Factory {
            androidx.media3.datasource.ByteArrayDataSource(byteArrayOf(0))
        }
        val engine = ui.runOnIdle {
            ExoPlayer.Builder(ctx).setUsePlatformDiagnostics(false)
                .setMediaSourceFactory(androidx.media3.exoplayer.source.DefaultMediaSourceFactory(local))
                .build().also {
                    playback.bind(it)
                    playback.watch(listOf(song))
                    playback.seek(23_000)
                }
        }
        val loading = java.util.concurrent.CountDownLatch(1)
        try {
            ui.setContent {
                FullPlayer(playback, ctx.library, {}, {}, loadVideo = {
                    loading.await(50, java.util.concurrent.TimeUnit.SECONDS)
                    emptyList()
                })
            }
            ui.onNodeWithContentDescription("Jeda video").assertIsDisplayed()
            ui.onNodeWithText("0:23 / 60:00").assertIsDisplayed()
            ui.onNodeWithContentDescription("Posisi video").assertIsNotEnabled()
            ui.onNodeWithContentDescription("Takarir otomatis").assertIsDisplayed()
            ui.onNodeWithContentDescription("Layar penuh").assertIsDisplayed()
            ui.onNodeWithContentDescription("Setelan video").performClick()
            ui.onNodeWithContentDescription("Kecepatan video").assertIsDisplayed()
            ui.onNodeWithContentDescription("Tutup setelan").performClick()
            ui.runOnIdle {
                val lifecycle = ui.activity.lifecycle as androidx.lifecycle.LifecycleRegistry
                lifecycle.handleLifecycleEvent(androidx.lifecycle.Lifecycle.Event.ON_PAUSE)
                assertNull(playback.videoKey)
                assertTrue(engine.playWhenReady)
                assertEquals(23_000L, engine.currentPosition)
                lifecycle.handleLifecycleEvent(androidx.lifecycle.Lifecycle.Event.ON_RESUME)
            }
            ui.onNodeWithContentDescription("Putar video di sampul").assertIsDisplayed()
        } finally {
            loading.countDown()
            ui.runOnIdle { playback.unbind(); engine.release() }
        }
    }

    @Test fun miniPlayerOnlyExpandsThenFullPlayerOpensArtistAfterRetry() {
        val ctx = ApplicationProvider.getApplicationContext<BrekayApp>()
        val playback = Playback()
        val seed = Song("Evaluasi", "Hindia - Topic", "indie", "original")
        val other = Song("Cincin", "Hindia", "indie", "another")
        var calls = 0
        val flaky = object : MusicSource by source {
            override fun search(query: String): List<Song> {
                require(query == "Hindia")
                if (++calls == 1) throw java.io.IOException("No internet")
                return listOf(seed, other, other, Song("Hasil daring", "Hindia", "indie", "online"),
                    Song("Salah artis", "Hindia Tribute", ""))
            }
        }
        val engine = ui.runOnIdle {
            ExoPlayer.Builder(ctx).setUsePlatformDiagnostics(false).build().apply {
                setMediaItem(seed.mediaItem(), 42000L)
            }
        }
        val player = object : androidx.media3.common.ForwardingPlayer(engine) {
            override fun prepare() {}
            override fun play() {}
        }
        try {
            ui.runOnIdle { playback.bind(player) }
            val search = SongSearch(flaky)
            val library = Library(ctx)
            ui.setContent { BrekayScreen(library, playback, search) }
            ui.onAllNodesWithText("Hindia").onLast().performClick()
            ui.onNodeWithText("SEDANG DIPUTAR").assertIsDisplayed()
            ui.onNodeWithText("LAGU ARTIS").assertDoesNotExist()
            ui.onAllNodesWithText("Hindia").onLast().performClick()
            ui.waitUntil(5000) {
                ui.onAllNodesWithContentDescription("Coba lagi mencari lagu artis").fetchSemanticsNodes().isNotEmpty()
            }
            ui.onNodeWithText("Rumah ke Rumah").assertIsDisplayed()
            ui.onNodeWithContentDescription("Coba lagi mencari lagu artis").performClick()
            // Cincin is also present in the offline catalog before the retry completes.
            ui.waitUntil(12000) { ui.onAllNodesWithText("Hasil daring").fetchSemanticsNodes().isNotEmpty() }
            ui.runOnIdle {
                assertTrue(search.query.isEmpty())
                assertEquals(42_000L, player.currentPosition)
                assertEquals(listOf(seed), playback.queue)
            }
            ui.onNodeWithText("Cincin").performScrollTo().performClick()
            ui.onNodeWithText("SEDANG DIPUTAR").assertIsDisplayed()
            ui.runOnIdle {
                assertEquals(other, playback.song)
                assertEquals(1, playback.queue.count { it.title == "Evaluasi" })
                assertTrue(playback.queue.all { it.leadArtist() == "Hindia" })
            }
        } finally {
            ui.runOnIdle { playback.unbind(); engine.release() }
        }
    }

    @Test fun ownPlaylistCanBeCreatedFilledRenamedEmptiedAndKept() {
        val library = Library(ApplicationProvider.getApplicationContext<BrekayApp>())
        val search = SongSearch(source)
        val playback = Playback()
        ui.setContent { BrekayScreen(library, playback, search) }
        ui.onNodeWithText("Koleksi").performClick()
        ui.onNodeWithText("Playlist").performClick()
        ui.onNodeWithText("Buat playlist").performClick()
        ui.onNode(hasSetTextAction()).performTextInput("Musik sore")
        ui.onNodeWithText("Simpan").performClick()
        ui.onNodeWithText("Musik sore").assertIsDisplayed()
        ui.onNodeWithText("Cari lagu").performScrollTo().performClick()
        ui.onNode(hasSetTextAction()).performTextInput("Hindia")
        ui.waitUntil(12_000) { ui.onAllNodesWithContentDescription("Opsi Evaluasi").fetchSemanticsNodes().isNotEmpty() }
        ui.onNodeWithContentDescription("Opsi Evaluasi").performClick()
        ui.onNodeWithText("Tambahkan ke playlist").performClick()
        ui.onNodeWithText("Musik sore").performClick()
        ui.onNodeWithText("Koleksi").performClick()
        ui.onNodeWithText("Musik sore").performClick()
        ui.onNodeWithText("Ubah nama").performClick()
        ui.onNode(hasSetTextAction()).performTextReplacement("Senja di jalan")
        ui.onNodeWithText("Simpan").performClick()
        ui.onNodeWithText("Senja di jalan").assertIsDisplayed()
        ui.onNodeWithText("Evaluasi").performScrollTo().assertIsDisplayed()
        capture("Buatan")
        ui.onNodeWithContentDescription("Keluarkan Evaluasi").performClick()
        ui.onNodeWithText("Keluarkan").performClick()
        ui.runOnIdle { assertTrue(library.shelf.lists.single().songs.isEmpty()) }
    }

    @Test fun equalizerLiveControlsAndReset() {
        val library = Library(ApplicationProvider.getApplicationContext<BrekayApp>())
        val search = SongSearch(source)
        val playback = Playback()
        ui.setContent { BrekayScreen(library, playback, search) }
        ui.onNodeWithContentDescription("Pengaturan").performClick()
        ui.onNodeWithText("Equalizer").performClick()
        ui.onNodeWithText("Rock").performClick()
        ui.runOnIdle { assertEquals(EqState(true, presets.getValue("Rock")), library.eq) }
        capture("Equalizer")
        ui.onNodeWithContentDescription("Atur 60 Hz").performSemanticsAction(
            androidx.compose.ui.semantics.SemanticsActions.SetProgress) { it(-5f) }
        ui.onNodeWithText("Kustom").assertIsDisplayed()
        ui.runOnIdle { assertEquals(-5, library.eq.levels.first()) }
        ui.onNodeWithText("Atur ulang").performScrollTo().performClick()
        ui.runOnIdle { assertEquals(EqState(true), library.eq) }
        ui.onNodeWithContentDescription("Kembali").performScrollTo().performClick()
        ui.onNodeWithText("Pengaturan").assertIsDisplayed()
        ui.onNodeWithText("Pemutaran dan pencarian", substring = true).assertDoesNotExist()
        capture("Audio")
    }

    @Test fun homeIgnoresLegacyWorldChartAndOpensIndonesiaOffline() {
        val ctx = ApplicationProvider.getApplicationContext<BrekayApp>()
        val library = Library(ctx)
        library.saveData(true)
        val prefs = ctx.getSharedPreferences("charts", 0)
        val editor = prefs.edit()
        val indonesia = mixes[0].songs.take(6)
        val world = mixes[7].songs.take(6)
        for ((chart, tracks) in listOf("ID" to indonesia, "WORLD" to world)) {
            editor.putLong("date$chart", System.currentTimeMillis())
            editor.putString(chart, org.json.JSONArray(tracks.map(Song::encode)).toString())
        }
        editor.apply()
        val search = SongSearch(YoutubeMusicSource())
        val playback = Playback()
        ui.setContent { BrekayScreen(library, playback, search) }
        ui.waitUntil(6000) { ui.onAllNodesWithText("Trending Indonesia").fetchSemanticsNodes().isNotEmpty() }
        ui.onNodeWithText("Trending Indonesia").performScrollTo().assertIsDisplayed()
        ui.onNode(hasScrollToIndexAction() and hasAnyDescendant(hasText("Trending Indonesia")))
            .performScrollToIndex(2)
        ui.onNodeWithText("Trending Dunia").assertDoesNotExist()
        ui.onNodeWithText("Mix Brekay").assertIsDisplayed()
        ui.onNodeWithContentDescription("Lihat semua Trending Indonesia").performClick()
        ui.onNodeWithText("Tangga lagu").assertIsDisplayed()
        ui.onNodeWithText("Evaluasi").assertIsDisplayed()
        ui.onNodeWithText("Unduh semua").assertIsDisplayed()
        ui.onNodeWithText("Simpan").performClick()
        ui.runOnIdle { assertEquals(indonesia, library.shelf.lists.single().songs) }
    }

    @Test fun dailyMixGridOpensAndSavesFullList() {
        val ctx = ApplicationProvider.getApplicationContext<BrekayApp>()
        val library = Library(ctx)
        library.saveData(true)
        val search = SongSearch(source)
        val playback = Playback()
        ui.setContent { BrekayScreen(library, playback, search) }
        ui.onNode(hasScrollToIndexAction() and hasAnyDescendant(hasText("Mix untukmu"))).performScrollToIndex(2)
        ui.onNodeWithText("Daily Mix 1").assertIsDisplayed()
        ui.onNodeWithText("Lagi Viral").assertIsDisplayed()
        capture("MixBaru")
        ui.onNodeWithContentDescription("Lihat semua Mix Brekay").performClick()
        ui.onNodeWithText("Daily Mix 6").assertIsDisplayed()
        // Allow Coil to finish the six local cover decodes before taking the screenshot.
        val start = System.nanoTime()
        ui.waitUntil(3000) { System.nanoTime() - start > 450_000_000L }
        capture("DailyMix")
        ui.onNode(hasScrollToIndexAction() and hasAnyDescendant(hasText("Daily Mix 1"))).performScrollToIndex(3)
        ui.onNodeWithText("Mega Hit Mix").assertIsDisplayed()
        ui.onNodeWithText("Hot Hits Indonesia").assertIsDisplayed()
        capture("Hits")
        ui.onNodeWithText("Cari").performClick()
        ui.onNodeWithText("Daily Mix 1").performClick()
        ui.onNodeWithText("Indie & akustik  ·  50 lagu").assertIsDisplayed()
        ui.onNodeWithText("Simpan").performClick()
        ui.runOnIdle { assertEquals(50, Library(ctx).shelf.lists.single().songs.size) }
        capture("DailyList")
    }

    @Test fun playerModesAndSimilarSongs() {
        val ctx = ApplicationProvider.getApplicationContext<BrekayApp>()
        val library = Library(ctx)
        library.saveData(true)
        val playback = Playback()
        val seed = mixes.first().songs.first()
        val engine = ui.runOnIdle {
            ExoPlayer.Builder(ctx).setUsePlatformDiagnostics(false).build().apply {
                setMediaItem(seed.mediaItem())
            }
        }
        val player = object : androidx.media3.common.ForwardingPlayer(engine) {
            override fun prepare() {}
            override fun play() {}
        }
        ui.runOnIdle { playback.bind(player) }
        try {
            ui.setContent { FullPlayer(playback, library, {}, {}) }
            ui.onNodeWithContentDescription("Acak").assertIsNotSelected().performTouchInput { click() }
            ui.onNodeWithContentDescription("Acak").assertIsSelected()
            ui.onNodeWithContentDescription("Ulang").performClick().assertIsSelected()
            ui.onNodeWithContentDescription("Sukai Evaluasi").performClick()
            ui.onNodeWithContentDescription("Hapus dari favorit").assertIsDisplayed()
            capture("Tombol")
            val first = ui.runOnIdle { relatedQueue(seed, playback.queue, library).first() }
            val scroll = ui.onNode(hasScrollToIndexAction())
            scroll.performScrollToIndex(1)
            ui.onNodeWithText("Lagu serupa").assertIsDisplayed()
            ui.onNodeWithText(first.title).assertIsDisplayed()
            capture("Serupa")
            ui.runOnIdle { assertEquals(listOf(seed), playback.queue) }
            ui.onNodeWithContentDescription("Tambahkan ${first.title} ke antrean").performClick()
            ui.runOnIdle { assertEquals(listOf(seed, first), playback.queue) }
            ui.onNodeWithText(first.title).performClick()
            ui.runOnIdle { assertEquals(first, playback.song) }
            ui.onNodeWithText("SEDANG DIPUTAR").assertIsDisplayed()
        } finally {
            ui.runOnIdle { playback.unbind(); engine.release() }
        }
    }

    @Test fun playerLooksUpUnfamiliarArtistOnlyAfterSwiping() {
        val ctx = ApplicationProvider.getApplicationContext<BrekayApp>()
        val library = Library(ctx)
        val seed = Song("Judul pertama", "Penyanyi baru", "", "id1")
        val other = seed.copy(title = "Judul kedua", videoId = "id2")
        val calls = java.util.concurrent.atomic.AtomicInteger()
        val remote = object : MusicSource by source {
            override fun search(query: String): List<Song> {
                calls.incrementAndGet()
                return listOf(seed, other, other)
            }
        }
        val playback = Playback(remote, library)
        val player = ui.runOnIdle {
            ExoPlayer.Builder(ctx).setUsePlatformDiagnostics(false).build().apply {
                setMediaItem(seed.mediaItem())
                playback.bind(this)
            }
        }
        try {
            ui.setContent { FullPlayer(playback, library, {}, {}) }
            ui.onNodeWithText(seed.title).assertIsDisplayed()
            assertEquals(0, calls.get())
            ui.onNode(hasScrollToIndexAction()).performTouchInput { swipeUp(durationMillis = 600) }
            ui.waitUntil(5000) { ui.onAllNodesWithText(other.title).fetchSemanticsNodes().isNotEmpty() }
            ui.onNodeWithText(other.title).assertIsDisplayed()
            ui.runOnIdle { assertEquals(listOf(seed), playback.queue) }
            assertEquals(1, calls.get())
        } finally {
            ui.runOnIdle { playback.unbind(); player.release() }
        }
    }

    @Test fun navigateSaveAndViewQueue() {
        val ctx = ApplicationProvider.getApplicationContext<BrekayApp>()
        val playback = Playback()
        val search = SongSearch(source)
        val library = Library(ctx)
        while (search.feed.order("Semua").first().name != "Indie Lokal") search.feed.refresh()
        ui.setContent { BrekayScreen(library, playback, search) }
        ui.onNodeWithText("Indie Lokal").assertIsDisplayed()
        capture("Beranda")
        ui.onNodeWithText("Galau").performClick()
        ui.onNodeWithText("Patah Hati").assertIsDisplayed()
        ui.onNodeWithText("Semua").performClick()
        ui.onNodeWithText("Indie Lokal").performClick()
        ui.onNodeWithText("Simpan").performClick()
        ui.onNodeWithText("Tersimpan").assertIsDisplayed()
        capture("Playlist")
        ui.onNodeWithContentDescription("Sukai Evaluasi").performClick()
        ui.onNodeWithText("Koleksi").performClick()
        ui.onNodeWithText("lossless", substring = true, ignoreCase = true).assertDoesNotExist()
        ui.onNodeWithText("Evaluasi").assertIsDisplayed()
        ui.onNodeWithText("Cari").performClick()
        capture("Cari")
        ui.onNode(hasSetTextAction()).performTextInput("Hindia")
        ui.waitUntil(6000) { !search.busy }
        ui.onNodeWithText("Evaluasi").assertIsDisplayed()
        ui.onNodeWithText("Beranda").performClick()
        val player = ui.runOnIdle {
            ExoPlayer.Builder(ctx).setUsePlatformDiagnostics(false).build().apply {
                setMediaItems(mixes.first().songs.map(Song::mediaItem))
                playback.bind(this)
            }
        }
        try {
            ui.onAllNodesWithText("Evaluasi").onLast().performClick()
            ui.onNodeWithText("SEDANG DIPUTAR").assertIsDisplayed()
            capture("Pemutar")
            ui.onAllNodesWithText("Hindia").onLast().performClick()
            ui.onNodeWithText("LAGU ARTIS").assertIsDisplayed()
            ui.onNodeWithText("Secukupnya").assertIsDisplayed()
            ui.onNodeWithText("Nina").assertDoesNotExist()
            ui.runOnIdle {
                assertEquals(mixes.first().songs, playback.queue)
                assertEquals("Hindia", search.query)
            }
            capture("Artis")
            ui.onNodeWithContentDescription("Kembali dari artis").performClick()
            ui.onNodeWithContentDescription("Info lagu").assertDoesNotExist()
            ui.onNodeWithContentDescription("Putar video di sampul").assertIsDisplayed()
            ui.onNodeWithContentDescription("Putar sampul").performClick()
            ui.onNodeWithContentDescription("Sampul persegi").assertIsDisplayed()
            capture("Vinyl")
            ui.onNodeWithText("Antrean").performClick()
            ui.onNodeWithText("33x").assertIsDisplayed()
            ui.onNodeWithText("Simpan").performClick()
            ui.onNode(hasSetTextAction()).performTextInput("Musik sore")
            ui.onAllNodesWithText("Simpan").onLast().performClick()
            ui.runOnIdle { assertTrue(Library(ctx).shelf.lists.any { it.title == "Musik sore" }) }
        } finally {
            ui.runOnIdle { playback.unbind(); player.release() }
        }
    }
}
