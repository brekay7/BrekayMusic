package id.brekay.music

import androidx.media3.common.C
import androidx.media3.common.Player
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.session.MediaSession
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.*

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class VersionNineTest {
    private val ctx get() = ApplicationProvider.getApplicationContext<BrekayApp>()

    @Test fun playlistCrudAndDeduplication() {
        val shelf = Library(ctx).shelf
        assertNull(shelf.named("  "))
        val entry = requireNotNull(shelf.named("  Pagi  "))
        assertNull(shelf.named("pagi"))
        val restored = Library(ctx).shelf
        assertEquals(entry, restored.lists.single())
        val song = mixes.first().songs.first()
        val renamed = restored.named("Senja", entry)!!
        val updated = renamed.copy(songs = listOf(song))
        assertTrue(updated.containsTrack(song.copy(videoId = "different")))
        restored.save(updated)
        assertEquals(updated, Library(ctx).shelf.lists.single())
        restored.save(renamed)
        assertEquals(0, Library(ctx).shelf.lists.single().songs.size)
        restored.remove(entry.id)
        assertTrue(Library(ctx).shelf.lists.isEmpty())
    }

    @Test fun indonesiaChartUsesCachedResultsAndExpiresOffline() {
        val prefs = ctx.getSharedPreferences("charts", 0)
        val body = """{"feed":{"country":"id","results":[{},{"name":"A","artistName":"B"},{"name":"A","artistName":"B"}]}}"""
        var requests = 0
        val store = ChartStore(prefs) {
            requests++
            if (requests > 1) error("Offline")
            body
        }
        val start = 1000000000L
        assertTrue(store.read(false, start).tracks.isEmpty())
        assertEquals("A", store.read(true, start).tracks.single().title)
        assertEquals("B", store.read(true, start + 200).tracks.single().artist)
        assertEquals(1, requests)
        val old = store.read(true, start + 4 * 3600000)
        assertTrue(old.cached)
        assertEquals("B", old.tracks.single().artist)
        assertTrue(store.read(true, start + 49 * 3600000).tracks.isEmpty())
    }

    @Test fun mixHeroUsesAffinityAndMood() {
        val feed = HomeFeed()
        val preferred = mixes[5].songs
        assertEquals(mixes[5], feed.order("Semua", preferred).first())
        assertFalse(feed.order("Galau", preferred).contains(mixes[5]))
        val new = Song("Lagu baru", "Artis", "")
        assertTrue(personalMix(emptyList(), listOf(new), 1).songs.contains(new))
    }

    @Test fun eqProcessesPcmAndPersistsSettings() {
        val library = Library(ctx)
        val eq = MusicEqualizer { library.eq }
        eq.configure(AudioProcessor.AudioFormat(48000, 2, C.ENCODING_PCM_16BIT))
        fun tone(hz: Int): Double {
            eq.flush()
            val samples = ByteBuffer.allocateDirect(48000 * 4).order(ByteOrder.nativeOrder())
            repeat(48000) {
                samples.putShort((10000 * sin(2 * PI * hz * it / 48000)).toInt().toShort())
                samples.putShort(0)
            }
            samples.flip()
            eq.queueInput(samples)
            val output = eq.output
            assertEquals(48000 * 4, output.remaining())
            var energy = 0.0
            repeat(48000) {
                val v = output.short.toDouble()
                if (it >= 24000) energy += v * v
                assertEquals(0, output.short.toInt())
            }
            return sqrt(energy / 24000)
        }
        val original = tone(60)
        assertTrue(original in 7068.0..7073.0)
        library.changeEq(EqState(true, presets.getValue("Bass")))
        assertEquals(library.eq, Library(ctx).eq)
        assertTrue(tone(60) > tone(2400) * 1.7)
        library.changeEq(EqState(false, presets.getValue("Bass")))
        assertEquals(original, tone(60), 0.001)
    }

    @Test fun overlapNeverSilencesBothTracks() {
        listOf(600,1200,2000,3000,5000).forEach { ms ->
            val length = overlapMs(ms, 180000)
            assertEquals(ms.toLong(), length)
            for (time in 0..length step 10) {
                val (a, b) = overlapGains(time, length)
                assertEquals(1f, a * a + b * b, .00001f)
            }
            assertEquals(0f to 1f, overlapGains(length, length))
        }
        assertEquals(0L, overlapMs(1000, C.TIME_UNSET))
        assertEquals(300L, overlapMs(5000, 900))
        assertEquals(0L, overlapMs(0, 100000))
    }

    @Test fun secondPlayerPreparedOnlyNearBoundaryAndFollowsPause() {
        val library = Library(ctx)
        library.setTransition(2000)
        class Deck {
            val delegate = ExoPlayer.Builder(ctx).setUsePlatformDiagnostics(false).build()
            var position = 0L
            var playing = false
            var released = false
            var prepared = false
            var ready = false
            val player = java.lang.reflect.Proxy.newProxyInstance(ExoPlayer::class.java.classLoader,
                arrayOf(ExoPlayer::class.java)) { _, method, args ->
                when (method.name) {
                    "getDuration" -> 180000L
                    "getCurrentPosition" -> position
                    "isPlaying", "getPlayWhenReady" -> playing
                    "getPlaybackState" -> if (ready) Player.STATE_READY else Player.STATE_BUFFERING
                    "play" -> { playing = true }
                    "pause" -> { playing = false }
                    "prepare" -> { prepared = true }
                    "release" -> { released = true }
                    else -> method.invoke(delegate, *(args ?: emptyArray()))
                }
            } as ExoPlayer
        }
        val a = Deck()
        val b = Deck()
        a.player.setMediaItems(mixes.first().songs.map(Song::mediaItem), 2, 0L)
        var current = a.player
        val mixer = Crossfade(library, { b.player }) { current = it }
        try {
            a.ready = true
            a.playing = true
            a.position = 30000
            mixer.step(current)
            assertFalse(b.prepared)
            a.position = 171000
            mixer.step(current)
            assertTrue(b.prepared)
            assertFalse(b.playing)
            a.position = 178000
            mixer.step(current)
            assertEquals(1f, a.player.volume)
            assertSame(a.player, current)
            b.ready = true
            mixer.step(current)
            assertSame(b.player, current)
            assertEquals(3, current.currentMediaItemIndex)
            assertTrue(a.playing && b.playing)
            a.position = 179000
            b.position = 1000
            mixer.step(current)
            assertEquals(.7071f, current.volume, .001f)
            assertEquals(.7071f, a.player.volume, .001f)
            b.playing = false
            mixer.step(current)
            assertFalse(a.playing)
            b.playing = true
            mixer.step(current)
            assertTrue(a.playing)
            b.position = 2000
            mixer.step(current)
            assertTrue(a.released)
            assertEquals(1f, b.player.volume)
        } finally {
            mixer.reset()
            a.delegate.release()
            b.delegate.release()
        }
    }

    @Test fun shuffleAndRepeatSurviveSessionSwitch() {
        fun deck() = ExoPlayer.Builder(ctx).setUsePlatformDiagnostics(false).build()
        val a = deck()
        val b = deck()
        val session = MediaSession.Builder(ctx, a).build()
        try {
            a.setMediaItems(mixes.first().songs.map(Song::mediaItem), 4, 0)
            a.shuffleModeEnabled = true
            a.repeatMode = Player.REPEAT_MODE_ALL
            val target = a.nextMediaItemIndex
            b.followQueue(a, target)
            session.player = b
            assertEquals(target, session.player.currentMediaItemIndex)
            assertEquals(a.currentMediaItemIndex, session.player.previousMediaItemIndex)
            assertEquals(a.repeatMode, b.repeatMode)
            assertEquals(a.mediaItemCount, b.mediaItemCount)
        } finally {
            session.release()
            a.release()
            b.release()
        }
    }
}
