package id.brekay.music

import androidx.test.core.app.ApplicationProvider
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class ReleaseTest {
    private val release = JSONObject().put("tag_name", "v0.20.1")
        .put("assets", JSONArray().apply {
            for (device in listOf("HP", "TV")) {
                val name = "Brekay-Music-$device-0.20.1.apk"
                put(JSONObject().put("name", name).put("size", 5000000)
                    .put("digest", "sha256:" + "a".repeat(64))
                    .put("browser_download_url", "https://github.com/brekay7/BrekayMusic/releases/download/v0.20.1/$name"))
            }
        })

    @Test fun stableUpdateForThisDeviceOnly() {
        assertTrue(releaseFor(release, "0.9.1", "HP")!!.url.endsWith("-HP-0.20.1.apk"))
        assertTrue(releaseFor(release, "0.13.0", "TV")!!.url.endsWith("-TV-0.20.1.apk"))
        assertNull(releaseFor(release, "0.20.1", "TV"))
        assertNull(releaseFor(release, "1.0.0", "HP"))
        assertNull(releaseFor(release.put("prerelease", true), "0.1.0", "HP"))
    }

    @Test fun rejectUntrustedOrCorruptAssets() {
        val item = release.getJSONArray("assets").getJSONObject(0)
        item.put("digest", "sha256:bad")
        assertThrows(IllegalArgumentException::class.java) { releaseFor(release, "0.1.0", "HP") }
        item.put("digest", "sha256:" + "a".repeat(64)).put("browser_download_url", "https://example.org/unknown.apk")
        assertThrows(IllegalArgumentException::class.java) { releaseFor(release, "0.1.0", "HP") }
    }

    @Test fun coversFallbackOnlyForValidIds() {
        assertEquals(emptyList<String>(), coverUrls("", "../bad", true))
        assertEquals(listOf("https://i.ytimg.com/vi/abcdefghijk/hqdefault.jpg"), coverUrls("", "abcdefghijk", false))
        assertTrue(coverUrls("https://example.org/expired", "abcdefghijk", true).last().endsWith("hqdefault.jpg"))
    }

    @Test fun catalogLookupRecoversWithoutArtwork() {
        val target = Song("Café", "Penyanyi & Tamu", "", seconds = 180)
        val candidate = Song("Cafe (Official Audio)", "Penyanyi - Topic", "", "abcdefghijk", 179)
        var count = 0
        val source = object : MusicSource {
            override fun search(query: String): List<Song> {
                count++
                return if (count == 1) listOf(candidate.copy(title = "Cafe remix")) else listOf(candidate)
            }
            override fun searchPlaylists(query: String) = emptyList<Playlist>()
            override suspend fun playlistSongs(id: String) = emptyList<Song>()
            override fun audioStreams(song: Song) = listOf(AudioVariant("https://mock.googlevideo.com/media", 128, 140))
        }
        val resolver = StreamResolver(source, Library(ApplicationProvider.getApplicationContext<BrekayApp>()))
        assertEquals(candidate.videoId, resolver.choices(target, AudioQuality.NORMAL).id)
        assertEquals(2, count)
        assertEquals(candidate, resolve(target, source))
        assertEquals(2, count)
        assertNull(YoutubeMusicSource.matchSong(target, listOf(candidate.copy(title = "Cafe live"))))
        assertNull(YoutubeMusicSource.matchSong(target, listOf(candidate.copy(artist = "Tamu"))))
    }
}
