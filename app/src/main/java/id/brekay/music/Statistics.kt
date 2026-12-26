package id.brekay.music

import android.content.SharedPreferences
import androidx.compose.runtime.*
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
    var key by mutableStateOf(prefs.getString("activityId", null))
        private set
    fun consent(enabled: Boolean) {
        if (enabled == (key != null)) return
        key = if (enabled) UUID.randomUUID().toString() else null
        prefs.edit { putString("activityId", key) }
    }
}

@Composable
internal fun ActivityStats(stats: Statistics) {
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val id = stats.key ?: return
    LaunchedEffect(id, lifecycle) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            while (isActive) {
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
