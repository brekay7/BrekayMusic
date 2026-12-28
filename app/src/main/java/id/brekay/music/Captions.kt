@file:androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)

package id.brekay.music

import androidx.media3.extractor.text.SubtitleParser
import androidx.media3.extractor.text.webvtt.WebvttParser
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.Request
import java.util.Locale
import java.util.concurrent.TimeUnit

internal data class CaptionTrack(val language: String, val url: String, val automatic: Boolean) {
    val tag = language.removePrefix("a.").replace('_', '-')
    val label: String get() {
        val name = Locale.forLanguageTag(tag).getDisplayName(Locale.forLanguageTag("id")).ifBlank { tag }
        return if (automatic) "$name (otomatis)" else name
    }
}

internal fun captionChoices(tracks: List<CaptionTrack>): List<CaptionTrack> = tracks.filter {
    val link = it.url.toHttpUrlOrNull()
    it.tag.isNotBlank() && link != null && link.isHttps && link.port == 443 &&
        (link.host == "youtube.com" || link.host.endsWith(".youtube.com")) && link.encodedPath == "/api/timedtext"
}.distinctBy { it.tag to it.automatic }.sortedBy {
    val language = it.tag.substringBefore('-')
    when {
        language == "id" || language == "in" -> if (it.automatic) 1 else 0
        language == Locale.getDefault().language -> 2
        it.automatic -> 3
        else -> 4
    }
}

internal data class CaptionLine(val from: Long, val until: Long, val text: String)

internal fun parseCaptions(bytes: ByteArray): List<CaptionLine> = buildList {
    WebvttParser().parse(bytes, SubtitleParser.OutputOptions.allCues()) { block ->
        val text = block.cues.mapNotNull { it.text?.toString()?.trim()?.takeIf(String::isNotBlank) }
            .distinct().joinToString("\n")
        if (text.isNotBlank() && block.endTimeUs > block.startTimeUs)
            add(CaptionLine(block.startTimeUs / 1000, block.endTimeUs / 1000, text))
    }
}

internal fun List<CaptionLine>.lineAt(ms: Long): String? {
    val index = binarySearchBy(ms) { it.from }
    return getOrNull(if (index >= 0) index else -index - 2)?.takeIf { ms < it.until }?.text
}

// Isolate timed text from the media sources. Missing or malformed CC must not interrupt video.
private val textClient by lazy {
    client.newBuilder().followRedirects(false).callTimeout(9, TimeUnit.SECONDS).build()
}

internal fun fetchCaptions(track: CaptionTrack): List<CaptionLine> {
    require(captionChoices(listOf(track)).isNotEmpty())
    val call = textClient.newCall(Request.Builder().url(track.url).build())
    return call.execute().use { response ->
        check(response.isSuccessful)
        val source = requireNotNull(response.body).source()
        check(!source.request(2_097_153L))
        parseCaptions(source.readByteArray())
    }
}
