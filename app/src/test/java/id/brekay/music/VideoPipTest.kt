@file:androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)

package id.brekay.music

import android.app.AppOpsManager
import android.app.KeyguardManager
import android.app.PictureInPictureParams
import android.content.pm.PackageManager
import android.os.Looper
import android.os.PowerManager
import android.os.Process
import androidx.activity.ComponentActivity
import androidx.media3.datasource.ByteArrayDataSource
import androidx.media3.datasource.DataSource
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class VideoPipTest {
    class Host : ComponentActivity() {
        var lastParams: PictureInPictureParams? = null
        var manual = false
        var entered = false
        override fun setPictureInPictureParams(params: PictureInPictureParams) {
            if (manual) throw IllegalStateException("Auto entry unavailable")
            lastParams = params
        }
        override fun enterPictureInPictureMode(params: PictureInPictureParams): Boolean {
            entered = true
            return true
        }
        override fun isInPictureInPictureMode() = entered
    }

    private fun checkWindow(available: Boolean = true, test: (Host, VideoPip, VideoSession) -> Unit) {
        val controller = Robolectric.buildActivity(Host::class.java).setup()
        val host = controller.get()
        shadowOf(host.packageManager).setSystemFeature(PackageManager.FEATURE_PICTURE_IN_PICTURE, available)
        shadowOf(host.getSystemService(PowerManager::class.java)).setIsInteractive(true)
        shadowOf(host.getSystemService(KeyguardManager::class.java)).setKeyguardLocked(false)
        val pip = VideoPip(host)
        val decoder = VideoHandoffTest.Frames(videoDecoder(host))
        val state = VideoSession(decoder, DataSource.Factory { ByteArrayDataSource(byteArrayOf(0)) }, 3_200)
        try {
            pip.attach(state)
            state.load(listOf(VideoVariant(360, "memory://test")), 360)
            assertFalse(state.pipReady)
            state.onRenderedFirstFrame()
            pip.update(state)
            test(host, pip, state)
        } finally {
            pip.detach(state)
            state.release()
            controller.pause().stop().destroy()
        }
    }

    @Test fun homeWithActiveVideoOffersPauseAndResume() = checkWindow { host, pip, state ->
        val params = requireNotNull(host.lastParams)
        assertTrue(params.isAutoEnterEnabled)
        assertTrue(pip.keepVideoOnPause())
        assertFalse(pip.keepVideoOnStop())
        host.entered = true
        host.onPictureInPictureModeChanged(true, host.resources.configuration)
        assertTrue(pip.showing)
        assertTrue(pip.keepVideoOnStop())
        assertEquals("Jeda video", params.actions.single().title)
        params.actions.single().actionIntent.send()
        shadowOf(Looper.getMainLooper()).idle()
        assertFalse(state.requested)
        pip.update(state)
        val paused = requireNotNull(host.lastParams)
        assertFalse(paused.isAutoEnterEnabled)
        assertEquals("Putar video", paused.actions.single().title)
        paused.actions.single().actionIntent.send()
        shadowOf(Looper.getMainLooper()).idle()
        assertTrue(state.requested)
        host.onPictureInPictureModeChanged(false, host.resources.configuration)
        assertFalse(pip.showing)
    }

    @Test fun disabledPermissionAndScreenLockChooseAudioInstead() = checkWindow { host, pip, _ ->
        shadowOf(host.getSystemService(KeyguardManager::class.java)).setKeyguardLocked(true)
        assertFalse(pip.keepVideoOnPause())
        shadowOf(host.getSystemService(KeyguardManager::class.java)).setKeyguardLocked(false)
        shadowOf(host.getSystemService(AppOpsManager::class.java)).setMode(
            AppOpsManager.OPSTR_PICTURE_IN_PICTURE, Process.myUid(), host.packageName, AppOpsManager.MODE_IGNORED)
        assertFalse(pip.keepVideoOnPause())
        pip.onHome()
        assertFalse(host.entered)
    }

    @Test fun unsupportedDeviceNeverTriesToOpenAWindow() = checkWindow(false) { host, pip, _ ->
        pip.onHome()
        assertFalse(host.entered)
        assertNull(host.lastParams)
        assertFalse(pip.keepVideoOnPause())
    }

    @Test fun manualHomeEntryOnlyForPlayingVideo() = checkWindow { host, pip, state ->
        host.manual = true
        state.transport(false)
        pip.update(state)
        pip.onHome()
        assertFalse(host.entered)
        state.transport(true)
        pip.update(state)
        pip.onHome()
        assertTrue(host.entered)
        assertTrue(pip.keepVideoOnPause())
    }

    @Test fun aspectStaysWithinThePlatformRange() {
        for (aspect in listOf(Float.NaN, 0f, 50f, .01f, 16f / 9, 9f / 16)) {
            assertTrue(pipAspect(aspect).toFloat() in .419f..2.39f)
        }
    }
}
