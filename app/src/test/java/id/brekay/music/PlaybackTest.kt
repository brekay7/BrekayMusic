package id.brekay.music

import android.os.Looper
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.session.MediaController
import androidx.media3.session.MediaSession
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.util.concurrent.TimeUnit

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class PlaybackTest {
    @Test fun queueCrossesMediaSession() {
        val ctx = ApplicationProvider.getApplicationContext<BrekayApp>()
        val player = ExoPlayer.Builder(ctx).setUsePlatformDiagnostics(false).build()
        val session = MediaSession.Builder(ctx, player).build()
        val future = MediaController.Builder(ctx, session.token).buildAsync()
        val playback = Playback()
        fun settle() = shadowOf(Looper.getMainLooper()).idleFor(300, TimeUnit.MILLISECONDS)
        try {
            settle()
            val controller = future.get(2, TimeUnit.SECONDS)
            playback.bind(controller)
            val songs = mixes.first().songs
            controller.setMediaItems(songs.map(Song::mediaItem), 2, 0L)
            settle()
            assertEquals(songs, playback.queue)
            assertEquals(songs[2], playback.song)
            assertEquals(songs.size, player.mediaItemCount)
            val uri = player.currentMediaItem!!.localConfiguration!!.uri
            assertEquals(songs[2], Song.decode(uri.getQueryParameter("data")!!))
            playback.move(2, 4)
            settle()
            assertEquals(songs[2], playback.queue[4])
            assertEquals(4, playback.index)
            assertEquals(songs[2], playback.song)
            playback.add(mixes.last().songs.first())
            playback.shuffle()
            playback.cycleRepeat()
            settle()
            assertEquals(songs.size + 1, playback.queue.size)
            assertTrue(playback.shuffled)
            assertEquals(androidx.media3.common.Player.REPEAT_MODE_ALL, playback.repeat)
        } finally {
            playback.unbind()
            MediaController.releaseFuture(future)
            session.release()
            player.release()
        }
    }
}
