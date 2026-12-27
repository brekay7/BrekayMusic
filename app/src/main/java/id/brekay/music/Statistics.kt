package id.brekay.music

import android.content.SharedPreferences
import androidx.compose.runtime.*
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.core.content.edit
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.*
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.util.UUID

internal class Statistics(private val prefs: SharedPreferences) {
    var key by mutableStateOf(if (prefs.getBoolean("activityEnabled", true)) {
        prefs.getString("activityId", null) ?: UUID.randomUUID().toString().also { id ->
            prefs.edit { putString("activityId", id) }
        }
    } else null)
        private set
    val needsNotice get() = !prefs.contains("activityEnabled")
    fun acknowledge() { prefs.edit { putBoolean("activityEnabled", key != null) } }

    fun consent(enabled: Boolean) {
        if (enabled == (key != null)) return
        key = if (enabled) UUID.randomUUID().toString() else null
        prefs.edit {
            putBoolean("activityEnabled", enabled)
            putString("activityId", key)
        }
    }
}

@Composable
internal fun ActivityStats(stats: Statistics) {
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val id = stats.key ?: return
    val messages = remember { SnackbarHostState() }
    Box(Modifier.fillMaxSize().safeDrawingPadding().padding(bottom = 68.dp), Alignment.BottomCenter) {
        SnackbarHost(messages) { data ->
            Snackbar(snackbarData = data, containerColor = Surface, contentColor = White, actionColor = Accent)
        }
    }
    LaunchedEffect(id, lifecycle) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            if (stats.needsNotice) {
                val response = messages.showSnackbar(
                    "Statistik aktivitas aktif. ID acak, jenis perangkat dan versi dibagikan tanpa riwayat lagu.",
                    "Matikan", duration = SnackbarDuration.Long)
                if (response == SnackbarResult.ActionPerformed) {
                    stats.consent(false)
                    return@repeatOnLifecycle
                }
                stats.acknowledge()
            }
            while (isActive && stats.key == id) {
                withContext(Dispatchers.IO) {
                    val payload = JSONObject().put("id", id).put("device", edition).put("version", BuildConfig.VERSION_NAME)
                    val request = Request.Builder().url("https://brekay-music.gmbrekay.workers.dev/activity")
                        .post(payload.toString().toRequestBody("application/json".toMediaType())).build()
                    try { client.newCall(request).execute().close() } catch (_: java.io.IOException) { }
                }
                delay(300_000)
            }
        }
    }
}
