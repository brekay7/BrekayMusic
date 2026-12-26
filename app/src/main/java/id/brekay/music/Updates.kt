package id.brekay.music

import android.app.Application
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import androidx.core.content.edit
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.*
import okhttp3.Request
import org.json.JSONObject
import java.io.File
import java.security.MessageDigest
import java.util.concurrent.TimeUnit

private const val repo = "brekay7/BrekayMusic"
private const val dayMs = 86_400_000L
private const val maxSize = 100_000_000L
internal val edition = if (BuildConfig.TV) "TV" else "HP"
internal val LocalUpdates = staticCompositionLocalOf<Updates?> { null }
internal data class AppRelease(val version: String, val url: String, val size: Long, val sha: String)

private fun components(version: String): List<Int> {
    require(Regex("""(0|[1-9]\d{0,5})(\.(0|[1-9]\d{0,5})){2}""").matches(version))
    return version.split('.').map { it.toInt() }
}

internal fun releaseFor(json: JSONObject, installed: String, device: String): AppRelease? {
    if (json.optBoolean("draft") || json.optBoolean("prerelease")) return null
    val version = json.getString("tag_name").removePrefix("v")
    val diff = components(version).zip(components(installed)).firstOrNull { it.first != it.second }
    if (diff == null || diff.first < diff.second) return null
    val name = "Brekay-Music-$device-$version.apk"
    val url = "https://github.com/$repo/releases/download/v$version/$name"
    val assets = json.getJSONArray("assets")
    val asset = (0 until assets.length()).map { assets.getJSONObject(it) }
        .single { it.getString("name") == name }
    require(asset.getString("browser_download_url") == url)
    val digest = asset.getString("digest")
    require(digest.matches(Regex("sha256:[0-9a-f]{64}")))
    return AppRelease(version, url, asset.getLong("size").also { require(it in 1..maxSize) }, digest.substringAfter(':'))
}

private val releaseClient by lazy {
    client.newBuilder().followSslRedirects(false).callTimeout(150, TimeUnit.SECONDS).build()
}

@Suppress("DEPRECATION")
private fun validPackage(context: Context, file: File, version: String): Boolean {
    val manager = context.packageManager
    val flags = if (Build.VERSION.SDK_INT >= 28) PackageManager.GET_SIGNING_CERTIFICATES else PackageManager.GET_SIGNATURES
    val old = manager.getPackageInfo(context.packageName, flags)
    val next = manager.getPackageArchiveInfo(file.path, flags) ?: return false
    if (next.packageName != old.packageName || next.versionName != version) return false
    val signers = if (Build.VERSION.SDK_INT >= 28) {
        if (next.longVersionCode <= old.longVersionCode) return false
        old.signingInfo?.apkContentsSigners to next.signingInfo?.apkContentsSigners
    } else {
        if (next.versionCode <= old.versionCode) return false
        old.signatures to next.signatures
    }
    return !signers.first.isNullOrEmpty() && signers.first.contentEquals(signers.second)
}

private fun fetchPackage(context: Context, release: AppRelease): File {
    val folder = File(context.cacheDir, "releases").apply { mkdirs() }
    val part = File(folder, "update.tmp")
    val apk = File(folder, "brekay.apk")
    val digest = MessageDigest.getInstance("SHA-256")
    try {
        val request = Request.Builder().url(release.url).build()
        releaseClient.newCall(request).execute().use { response ->
            check(response.isSuccessful)
            val input = requireNotNull(response.body).byteStream()
            val buffer = ByteArray(32768)
            var total = 0L
            part.outputStream().use { output ->
                while (true) {
                    val count = input.read(buffer)
                    if (count < 0) break
                    total += count
                    check(total <= release.size)
                    digest.update(buffer, 0, count)
                    output.write(buffer, 0, count)
                }
            }
            check(total == release.size)
        }
        check(digest.digest().joinToString("") { "%02x".format(it) } == release.sha)
        check(part.renameTo(apk))
        if (!validPackage(context, apk, release.version)) {
            apk.delete()
            error("APK verification failed")
        }
        return apk
    } finally { part.delete() }
}

internal class Updates(app: Application) : AndroidViewModel(app) {
    private val prefs = app.getSharedPreferences("releases", Context.MODE_PRIVATE)
    var enabled by mutableStateOf(prefs.getBoolean("enabled", true))
        private set
    var notice by mutableStateOf<String?>(null)
        private set
    var release by mutableStateOf<AppRelease?>(null)
        private set
    var visible by mutableStateOf(false)
    var busy by mutableStateOf(false)
        private set
    var apk by mutableStateOf<File?>(null)
        private set

    fun enable(on: Boolean) {
        enabled = on
        prefs.edit { putBoolean("enabled", on) }
        if (on) checkNow(true)
    }

    fun checkNow(manual: Boolean = false) {
        if (busy) return
        val now = System.currentTimeMillis()
        if (!manual && (!enabled || now - prefs.getLong("checked", 0) in 0 until dayMs)) return
        busy = true
        notice = "Memeriksa versi…"
        viewModelScope.launch {
            try {
                val latest = withContext(Dispatchers.IO) {
                    val request = Request.Builder().url("https://api.github.com/repos/$repo/releases/latest")
                        .header("Accept", "application/vnd.github+json").build()
                    client.newCall(request).execute().use { response ->
                        check(response.isSuccessful)
                        releaseFor(JSONObject(requireNotNull(response.body).string()), BuildConfig.VERSION_NAME, edition)
                    }
                }
                prefs.edit { putLong("checked", now) }
                release = latest
                notice = if (latest == null) "Versi sudah terbaru." else "Versi ${latest.version} tersedia."
                visible = latest != null && (manual || enabled)
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                notice = "Belum bisa memeriksa versi. Coba lagi nanti."
            } finally { busy = false }
        }
    }

    fun download() {
        val latest = release ?: return
        if (busy) return
        busy = true
        notice = "Mengunduh dan memeriksa APK…"
        viewModelScope.launch {
            try {
                apk = withContext(Dispatchers.IO) { fetchPackage(getApplication(), latest) }
                notice = "APK terverifikasi. Konfirmasi pemasangan di Android."
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                notice = "Unduhan atau verifikasi gagal. Coba lagi."
            } finally { busy = false }
        }
    }

    fun offerInstall(context: Context, file: File) {
        apk = null
        try {
            val uri = FileProvider.getUriForFile(context, context.packageName + ".updates", file)
            context.startActivity(Intent(Intent.ACTION_VIEW)
                .setDataAndType(uri, "application/vnd.android.package-archive")
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION))
            visible = false
        } catch (_: Exception) {
            notice = "Pemasang tidak tersedia. Pasang APK dari GitHub Releases."
        }
    }
}

@Composable
internal fun UpdatePrompt(updates: Updates) {
    val context = LocalContext.current
    val release = updates.release ?: return
    if (!updates.visible) return
    updates.apk?.let { file -> LaunchedEffect(file) { updates.offerInstall(context, file) } }
    AlertDialog(onDismissRequest = { updates.visible = false },
        title = { Text("Brekay Music $edition · ${release.version}") },
        text = { Text(updates.notice.orEmpty() + "\nAndroid akan meminta konfirmasi sebelum memasang pembaruan.") },
        confirmButton = {
            TextButton(enabled = !updates.busy, onClick = updates::download) { Text("Unduh & pasang") }
        },
        dismissButton = { TextButton(onClick = { updates.visible = false }) { Text("Nanti") } },
        containerColor = Surface, titleContentColor = White, textContentColor = White)
}
