package id.brekay.music

import androidx.media3.datasource.DataSpec
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.schabi.newpipe.extractor.downloader.Downloader
import org.schabi.newpipe.extractor.downloader.Request
import org.schabi.newpipe.extractor.downloader.Response

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class SourceTest {
    internal class Fixtures : Downloader() {
        var requests = 0
        private fun fixture(name: String) = javaClass.getResource("/$name.json")!!.readText()

        override fun execute(request: Request): Response {
            requests++
            val url = request.url()
            val body = when {
                "/get_search_suggestions?" in url -> " ".repeat(512)
                "/search?" in url -> {
                    assertTrue(url.startsWith("https://music.youtube.com/"))
                    assertTrue(request.dataToSend()!!.decodeToString().contains("WEB_REMIX"))
                    if ("Eg-KAQwIABAAGAAgACgBMAB" in request.dataToSend()!!.decodeToString())
                        fixture("playlists") else fixture("results")
                }
                "/browse?" in url && "fields" in url ->
                    """{"header":{"playlistHeaderRenderer":{"title":{"simpleText":"Mix"}}}}"""
                "/browse?" in url -> fixture("tracks")
                "/visitor_id?" in url -> """{"responseContext":{"visitorData":"offline-test-visitor"}}"""
                "/sw.js_data" in url -> """[[null,null,[[[${"null,".repeat(16)}"2.0"]]]]]"""
                "/player?" in url -> fixture("player")
                "/next?" in url -> """{"contents":{},"responseContext":{"visitorData":"test"}}"""
                else -> error("Unexpected request: $url")
            }
            return Response(200, "OK", emptyMap(), body, url)
        }
    }

    @Test fun parseMusicAndResolveStreamWithoutNetwork() {
        val fixtures = Fixtures()
        val source = YoutubeMusicSource(fixtures)
        val results = source.search("Mocromaniac")
        assertEquals(2, results.size)
        assertEquals(Song("Tijd Loopt", "Fresku", "https://example.org/cover", "VWySSadZhXs", 242), results[0])
        val library = Library(ApplicationProvider.getApplicationContext<BrekayApp>())
        val resolver = StreamResolver(source, library)
        val spec = DataSpec(results.first().mediaItem().localConfiguration!!.uri)
        val stream = resolver.resolveDataSpec(spec)
        assertEquals("mock.googlevideo.com", stream.uri.host)
        assertEquals(DataSpec.HTTP_METHOD_POST, stream.httpMethod)
        assertNotEquals("139", stream.uri.getQueryParameter("itag"))
        val count = fixtures.requests
        val seek = resolver.resolveDataSpec(spec.subrange(8192))
        assertEquals(stream.uri, seek.uri)
        assertEquals(8192L, seek.position)
        assertEquals(count, fixtures.requests)
        resolver.invalidate()
        library.saveData(true)
        assertEquals("139", resolver.resolveDataSpec(spec).uri.getQueryParameter("itag"))
    }

    @Test fun publicPlaylistSearchAndOpening() = kotlinx.coroutines.runBlocking {
        val source = YoutubeMusicSource(Fixtures())
        val lists = source.searchPlaylists("Wilde Westen")
        assertEquals(2, lists.size)
        assertEquals("Ind S", lists.first().owner)
        assertEquals("PLnsWfX6ESFNvn5gyW62CanlAmiUwJZYT6", lists.first().id)
        assertEquals("Tijd Loopt", source.playlistSongs(lists.first().id).single().title)
    }

    @Test fun matchByArtistAndSong() {
        val target = Song("33x", "Perunggu", "indie")
        assertNull(YoutubeMusicSource.matchSong(target, listOf(target.copy(artist = "Other"))))
        assertEquals(target, YoutubeMusicSource.matchSong(target, listOf(target.copy(title = "33xxx"), target)))
        val song = Song("Sampai Jadi Debu", "Banda Neira", "pulang")
        val duet = song.copy(title = "Sampai Jadi Debu (feat. Gardika Gigih)")
        assertEquals(duet, YoutubeMusicSource.matchSong(song, listOf(duet)))
    }
}
