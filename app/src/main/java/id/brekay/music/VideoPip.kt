package id.brekay.music

import android.app.AppOpsManager
import android.app.KeyguardManager
import android.app.PendingIntent
import android.app.PictureInPictureParams
import android.app.RemoteAction
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.graphics.Rect
import android.graphics.drawable.Icon
import android.os.Build
import android.os.PowerManager
import android.util.Rational
import androidx.activity.ComponentActivity
import androidx.compose.runtime.*
import androidx.core.content.ContextCompat
import kotlin.math.roundToInt

internal val LocalPip = compositionLocalOf { false }

internal fun pipAspect(ratio: Float): Rational {
    val safe = if (ratio.isFinite() && ratio > 0) ratio.coerceIn(0.42f, 2.38f) else 16f / 9f
    return Rational((safe * 1000).roundToInt(), 1000)
}

// The activity keeps only the currently attached video. Android owns the mini window.
internal class VideoPip(private val activity: ComponentActivity) {
    private val available = activity.packageManager.hasSystemFeature(PackageManager.FEATURE_PICTURE_IN_PICTURE)
    private val action = activity.packageName + ".PIP_TOGGLE"
    private var current: VideoSession? = null
    private var source: Rect? = null
    private var auto = false
    private var entering = false
    var showing by mutableStateOf(false)
        private set

    private val buttons = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            if (intent.action == action && showing) current?.let { it.transport(!it.requested) }
        }
    }

    init {
        activity.addOnPictureInPictureModeChangedListener {
            showing = it.isInPictureInPictureMode
            entering = false
        }
    }

    fun attach(session: VideoSession) {
        current = session
        if (available) ContextCompat.registerReceiver(activity, buttons, IntentFilter(action),
            ContextCompat.RECEIVER_NOT_EXPORTED)
    }

    fun detach(session: VideoSession) {
        if (current !== session) return
        if (available) activity.unregisterReceiver(buttons)
        current = null
        source = null
        auto = false
        entering = false
        if (available && Build.VERSION.SDK_INT >= 31 && !activity.isDestroyed) runCatching {
            activity.setPictureInPictureParams(PictureInPictureParams.Builder()
                .setAutoEnterEnabled(false).setActions(emptyList()).build())
        }
    }

    @Suppress("DEPRECATION")
    private fun allowed() = available && runCatching {
        val mode = activity.getSystemService(AppOpsManager::class.java)?.checkOpNoThrow(
            AppOpsManager.OPSTR_PICTURE_IN_PICTURE, android.os.Process.myUid(), activity.packageName)
        mode != AppOpsManager.MODE_IGNORED && mode != AppOpsManager.MODE_ERRORED
    }.getOrDefault(true)

    private fun unlocked() = activity.getSystemService(PowerManager::class.java)?.isInteractive == true &&
        activity.getSystemService(KeyguardManager::class.java)?.isKeyguardLocked != true

    private fun params(video: VideoSession): PictureInPictureParams {
        val builder = PictureInPictureParams.Builder().setAspectRatio(pipAspect(video.aspect))
        source?.let { builder.setSourceRectHint(it) }
        if (Build.VERSION.SDK_INT >= 31) builder.setAutoEnterEnabled(video.pipReady).setSeamlessResizeEnabled(true)
        val icon = if (video.requested) R.drawable.ic_pause else R.drawable.ic_play_arrow
        val label = if (video.requested) "Jeda video" else "Putar video"
        val toggle = PendingIntent.getBroadcast(activity, 0, Intent(action).setPackage(activity.packageName),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        return builder.setActions(listOf(RemoteAction(Icon.createWithResource(activity, icon), label, label, toggle))).build()
    }

    fun bounds(rect: Rect) {
        if (available && !showing && !rect.isEmpty && rect != source) {
            source = rect
            current?.let { update(it) }
        }
    }

    fun update(video: VideoSession) {
        if (!available || current !== video) return
        val applied = runCatching { activity.setPictureInPictureParams(params(video)) }.isSuccess
        auto = Build.VERSION.SDK_INT >= 31 && applied && video.pipReady
    }

    // Android 12+ enters from the Home gesture itself. Older releases use the leave hint.
    fun onHome() {
        val video = current ?: return
        if (!allowed() || auto || showing || !video.pipReady || !unlocked()) return
        entering = runCatching { activity.enterPictureInPictureMode(params(video)) }.getOrDefault(false)
    }

    fun keepVideoOnPause(): Boolean = allowed() && unlocked() &&
        (showing || entering || (auto && current?.pipReady == true))

    fun keepVideoOnStop(): Boolean = available && unlocked() && activity.isInPictureInPictureMode
}
