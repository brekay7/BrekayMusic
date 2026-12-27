package id.brekay.music

import android.graphics.Bitmap
import androidx.activity.ComponentActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.core.view.drawToBitmap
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
@Config(sdk = [34], qualifiers = "w320dp-h640dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class UpdateControlsTest {
    @get:Rule val ui = createAndroidComposeRule<ComponentActivity>()
    private val app get() = ApplicationProvider.getApplicationContext<BrekayApp>()

    @Test fun switchChangesOnlyAutoChecksAndKeepsManualButtonAvailable() {
        val updates = Updates(app)
        ui.setContent {
            Column(Modifier.fillMaxSize().background(Black)) {
                PageTitle("Pengaturan")
                UpdateCard(updates)
            }
        }
        ui.onNodeWithText("Pembaruan otomatis").assertIsOn()
        ui.onNodeWithText("Periksa sekarang").assertIsDisplayed().assertIsEnabled()
        ui.onNodeWithText("Versi ${BuildConfig.VERSION_NAME}  ·  $edition").assertIsDisplayed()
        val image = ui.runOnIdle { ui.activity.findViewById<android.view.View>(android.R.id.content).drawToBitmap() }
        val dir = File("build/screens").apply { mkdirs() }
        File(dir, "Pembaruan-$edition.png").outputStream().use { image.compress(Bitmap.CompressFormat.PNG, 100, it) }
        ui.onNodeWithText("Pembaruan otomatis").performClick().assertIsOff()
        ui.onNodeWithText("Periksa sekarang").assertIsEnabled()
        ui.runOnIdle { assertFalse(Updates(app).enabled) }
    }

    @Test fun busyButtonShowsProgressAndPreventsDoubleDownload() {
        var progress by mutableStateOf<Int?>(null)
        var busy by mutableStateOf(false)
        var taps = 0
        ui.setContent {
            UpdateButton("Unduh & pasang", busy, progress, R.drawable.ic_download) { taps++; busy = true }
        }
        ui.onNodeWithText("Unduh & pasang").performClick()
        ui.onNodeWithText("Memeriksa versi…").assertIsNotEnabled()
        ui.runOnIdle { progress = 37 }
        ui.onNodeWithText("Mengunduh 37%").assertIsNotEnabled().performTouchInput { click() }
        ui.runOnIdle { progress = 100; assertEquals(1, taps) }
        ui.onNodeWithText("Memverifikasi APK…").assertIsNotEnabled()
    }
}
