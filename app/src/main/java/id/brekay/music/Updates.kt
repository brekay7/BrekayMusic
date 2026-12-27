package id.brekay.music

import android.app.Application
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import kotlinx.coroutines.flow.MutableStateFlow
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

private fun fetchPackage(context: Context, release: AppRelease, progress: (Int) -> Unit): File {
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
                    progress((total * 100 / release.size).toInt())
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

    val progress = MutableStateFlow<Int?>(null)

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
                if (latest != release) apk = null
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
        progress.value = 0
        notice = "Mengunduh pembaruan…"
        viewModelScope.launch {
            try {
                apk = withContext(Dispatchers.IO) {
                    fetchPackage(getApplication(), latest) { progress.value = it }
                }
                notice = "APK terverifikasi. Konfirmasi pemasangan di Android."
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                notice = "Unduhan atau verifikasi gagal. Coba lagi."
            } finally {
                progress.value = null
                busy = false
            }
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
internal fun UpdateCard(updates: Updates) {
    val progress by updates.progress.collectAsState()
    val release = updates.release
    val action = when {
        updates.apk != null -> "Pasang pembaruan"
        release != null -> "Lihat pembaruan"
        else -> "Periksa sekarang"
    }
    val shape = RoundedCornerShape(22.dp)
    Column(Modifier.padding(horizontal = inset, vertical = 10.dp).fillMaxWidth().clip(shape)
        .background(Brush.linearGradient(listOf(Color(0xFF2C2140), Color(0xFF201A29), Color(0xFF2B1B2A))))
        .border(1.dp, Violet.copy(.24f), shape).padding(16.dp)) {
        Row(Modifier.fillMaxWidth().tvFocus().toggleable(value = updates.enabled,
            role = Role.Switch, onValueChange = updates::enable), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(40.dp).background(Violet.copy(.14f), CircleShape), Alignment.Center) {
                Glyph(R.drawable.ic_upgrade, size = 25, tint = Violet)
            }
            Column(Modifier.weight(1f).padding(horizontal = 10.dp)) {
                Label("Pembaruan otomatis", 16, Heavy, lines = 2)
                Label("Versi ${BuildConfig.VERSION_NAME}  ·  $edition", 12, Bold, Accent)
            }
            Switch(checked = updates.enabled, onCheckedChange = null, colors = SwitchDefaults.colors(
                checkedThumbColor = Black, checkedTrackColor = Accent,
                uncheckedThumbColor = Grey, uncheckedTrackColor = Black.copy(.45f), uncheckedBorderColor = Grey.copy(.6f)))
        }
        Spacer(Modifier.height(12.dp))
        val hint = if (updates.enabled) "Periksa versi baru setiap hari saat aplikasi dibuka."
            else "Pemeriksaan otomatis mati. Kamu tetap bisa memeriksa versi secara manual."
        Label(hint, 13, color = Grey, lines = 4)
        if (!updates.busy) updates.notice?.let {
            Label(it, 13, Bold, if (release != null) Accent else White, Modifier.padding(top = 8.dp), lines = 3)
        }
        Spacer(Modifier.height(16.dp))
        UpdateButton(action, updates.busy, progress, if (release == null) R.drawable.ic_refresh else R.drawable.ic_download) {
            if (release == null) updates.checkNow(true) else updates.visible = true
        }
    }
}

@Composable
internal fun UpdateButton(label: String, busy: Boolean, progress: Int?, icon: Int, click: () -> Unit) {
    val text = when {
        progress == 100 -> "Memverifikasi APK…"
        progress != null -> "Mengunduh $progress%"
        busy -> "Memeriksa versi…"
        else -> label
    }
    Box(Modifier.fillMaxWidth().heightIn(min = 48.dp).clip(CircleShape)
        .background(Neon).tvFocus(true).clickable(enabled = !busy, role = Role.Button, onClick = click),
        contentAlignment = Alignment.Center) {
        if (progress != null) {
            Box(Modifier.matchParentSize()) {
                Box(Modifier.fillMaxHeight().fillMaxWidth(progress / 100f).background(White.copy(.3f)))
            }
        }
        Row(Modifier.padding(horizontal = 12.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            if (busy) CircularProgressIndicator(Modifier.size(18.dp), color = Black, strokeWidth = 2.dp)
            else Glyph(icon, size = 21, tint = Black)
            Spacer(Modifier.width(9.dp))
            Label(text, 14, Heavy, Black, lines = 2, center = true)
        }
    }
}

@Composable
internal fun UpdatePrompt(updates: Updates) {
    val context = LocalContext.current
    val release = updates.release ?: return
    if (!updates.visible) return
    val progress by updates.progress.collectAsState()
    updates.apk?.let { file -> LaunchedEffect(file) { updates.offerInstall(context, file) } }
    val size = String.format(java.util.Locale.forLanguageTag("id-ID"), "%.1f MB", release.size / 1_000_000.0)
    val close = { updates.visible = false }
    val tv = LocalTv.current || BuildConfig.TV
    CompositionLocalProvider(LocalTv provides tv) {
        AlertDialog(onDismissRequest = close,
            icon = { Glyph(R.drawable.ic_upgrade, size = 34, tint = Accent) },
            title = { Label("Pembaruan tersedia", 21, Heavy, lines = 2, center = true) },
            text = {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Label("Brekay Music $edition  ·  $size", 14, Bold, Grey)
                    Label("${BuildConfig.VERSION_NAME}   →   ${release.version}", 17, Heavy, Accent,
                        Modifier.padding(vertical = 10.dp))
                    Label(if (updates.busy) "Kamu bisa menutup jendela ini selama mengunduh."
                        else updates.notice?.takeUnless { it == "Versi ${release.version} tersedia." }
                            ?: "Android akan meminta konfirmasi sebelum memasang pembaruan.",
                        13, color = Grey, lines = 4, center = true)
                }
            },
            confirmButton = {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    UpdateButton("Unduh & pasang", updates.busy, progress, R.drawable.ic_download, updates::download)
                    TextButton(onClick = close, modifier = Modifier.tvFocus(true)) {
                        Label(if (updates.busy) "Sembunyikan" else "Nanti", 14, Bold, Grey)
                    }
                }
            },
            containerColor = Surface, titleContentColor = White, textContentColor = White)
    }
}
