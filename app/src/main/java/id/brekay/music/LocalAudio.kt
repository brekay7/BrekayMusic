package id.brekay.music

import android.content.ContentResolver
import android.content.Intent
import androidx.core.net.toUri
import java.util.Locale

// Keep access to local tracks saved by earlier versions.
private const val read = Intent.FLAG_GRANT_READ_URI_PERMISSION

fun releaseFile(resolver: ContentResolver, song: Song) {
    if (song.isLocal) runCatching { resolver.releasePersistableUriPermission(song.localUri.toUri(), read) }
}

fun Song.qualityLabel(): String = if (isLocal) {
    val rate = String.format(Locale.US, "%.1f", sampleRate / 1000.0).removeSuffix(".0")
    "$localFormat  •  $rate kHz"
} else ""
