package app.favuno.player

import app.favuno.player.data.M3uLibrary
import app.favuno.player.data.db.MediaKind
import app.favuno.player.data.net.ErrorKind
import app.favuno.player.data.net.SourceException
import app.favuno.player.data.net.Urls
import app.favuno.player.data.parser.M3uParser
import app.favuno.player.data.parser.M3uResult
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class M3uParserTest {
    private val base = "https://example.invalid/liste/test.m3u".toHttpUrl()
    private fun parse(text: String) = M3uParser.parse(text.byteInputStream(), base) as M3uResult.Playlist

    @Test fun mitgelieferteListe() {
        val list = M3uParser.parse(fixture("demo.m3u"), base) as M3uResult.Playlist
        assertEquals(3, list.entries.size)
        assertEquals("Küste, Nord", list.entries[1].name)
        assertEquals("https://example.invalid/liste/streams/zwei.ts", list.entries[1].url)
        assertEquals("demo.1", list.entries[0].tvgId)
        assertEquals("Ohne EPG", list.entries[2].group)
        assertEquals(0, list.skipped)
    }

    @Test fun hlsManifestIstKeineSenderliste() {
        assertEquals(M3uResult.HlsManifest, M3uParser.parse(fixture("segmente.m3u8"), base))
        assertEquals(M3uResult.HlsManifest, M3uParser.parse("#EXTM3U\n#EXT-X-STREAM-INF:BANDWIDTH=1\nlow.m3u8".byteInputStream(), base))
    }

    @Test fun bomUndZeilenenden() {
        for (eol in listOf("\n", "\r\n", "\r")) {
            val list = parse("\uFEFF#EXTM3U x-tvg-url=\"epg.xml.gz\"$eol#EXTINF:-1 group-title=\"A, B\",Größe$eol/x.ts$eol")
            assertEquals("Größe", list.entries.single().name)
            assertEquals("A, B", list.entries.single().group)
            assertEquals("https://example.invalid/x.ts", list.entries.single().url)
            assertEquals("https://example.invalid/liste/epg.xml.gz", list.epgUrl)
        }
    }

    @Test fun fehlerhafteEintraegeWerdenGezaehlt() {
        val list = parse("#EXTM3U\n#EXTINF:-1,Ohne Adresse\n#EXTINF:-1,Gut\nhttps://a.example/1\n#EXTINF:-1,Lokal\nfile:///etc/passwd\n#EXTINF:-1,RTP\nrtp://239.0.0.1:1\n#EXTINF:-1,Ende")
        assertEquals(listOf("Gut"), list.entries.map { it.name })
        assertEquals(4, list.skipped)
    }

    @Test fun anweisungenAusDerListeWerdenIgnoriert() {
        val list = parse("#EXTM3U\n#EXTINF:-1,A\n#EXTVLCOPT:http-user-agent=X\n#KODIPROP:inputstream=evil\nhttps://a.example/1.ts|User-Agent=X&Cookie=y")
        assertEquals("https://a.example/1.ts", list.entries.single().url)
    }

    @Test fun leerUndUngueltig() {
        assertEquals(ErrorKind.EMPTY, assertThrows(SourceException::class.java) { parse("#EXTM3U\n") }.kind)
        assertEquals(ErrorKind.BAD_FILE, assertThrows(SourceException::class.java) { parse("<html><body>Login</body></html>") }.kind)
        assertEquals(ErrorKind.BAD_FILE, assertThrows(SourceException::class.java) { parse("") }.kind)
    }

    @Test fun relativeAdressenOhneBasisEntfallen() {
        val list = M3uParser.parse("#EXTM3U\n#EXTINF:-1,A\nx.ts\n#EXTINF:-1,B\nhttps://a.example/b.ts".byteInputStream(), null) as M3uResult.Playlist
        assertEquals(listOf("B"), list.entries.map { it.name })
    }

    @Test fun grosseListe() {
        val text = buildString { append("#EXTM3U\n"); repeat(50_000) { append("#EXTINF:-1 tvg-id=\"c$it\" group-title=\"G${it % 40}\",Sender $it mit einem sehr langen Namen\nhttps://a.example/$it.ts\n") } }
        assertEquals(50_000, parse(text).entries.size)
    }

    @Test fun aufteilungInSenderFilmeUndSerien() {
        val list = parse("#EXTM3U\n#EXTINF:-1,Eins\nhttps://a.example/1.ts\n#EXTINF:-1,Eins\nhttps://a.example/2.ts\n#EXTINF:-1 group-title=\"Kino\",Ein Film\nhttps://a.example/f.mkv\n#EXTINF:-1,Die Serie S01E02 Zwei\nhttps://a.example/s2.mp4\n#EXTINF:-1,Die Serie S01 E01\nhttps://a.example/s1.mp4")
        val r = M3uLibrary.build(1, list.entries) { it.toByteArray() }
        assertEquals(2, r.channels.size)
        assertNotEquals(r.channels[0].key, r.channels[1].key)
        assertEquals(listOf(MediaKind.MOVIE, MediaKind.SERIES), r.media.map { it.kind })
        assertEquals(2, r.episodes.size)
        assertEquals("Zwei", r.episodes[0].title)
        // Stabile Schluessel bei erneuter Aktualisierung in anderer Reihenfolge
        val again = M3uLibrary.build(1, list.entries.drop(2) + list.entries.take(1)) { it.toByteArray() }
        assertEquals(r.channels[0].key, again.channels[0].key)
    }

    @Test fun adressen() {
        assertEquals("https://tv.example.org/", Urls.parseServer("tv.example.org")!!.toString())
        assertEquals("http://tv.example.org:8080/pfad/x", Urls.parseServer(" http://tv.example.org:8080/pfad/x/ ")!!.toString())
        assertEquals("https://tv.example.org:8443/a", Urls.parseServer("https://u:p@tv.example.org:8443/a/get.php?username=u&password=p")!!.toString())
        for (bad in listOf("", "ftp://a.example", "https://", "tv example org", "abc")) assertNull(bad, Urls.parseServer(bad))
        assertTrue(Urls.parse("https://10.0.0.2:80/x") != null)
    }
}
