package app.favuno.player

import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.favuno.player.data.ImportStage
import app.favuno.player.data.Playable
import app.favuno.player.data.SourceInput
import app.favuno.player.data.SourceRepository
import app.favuno.player.data.db.ChannelHistoryEntity
import app.favuno.player.data.db.LockEntity
import app.favuno.player.data.db.MarkEntity
import app.favuno.player.data.db.MediaKind
import app.favuno.player.data.db.ProgressEntity
import app.favuno.player.data.db.SourceType
import app.favuno.player.data.net.ErrorKind
import app.favuno.player.data.net.Http
import app.favuno.player.data.net.SourceException
import app.favuno.player.data.secure.SourceSecret
import app.favuno.player.data.xtream.XtreamClient
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import mockwebserver3.Dispatcher
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import mockwebserver3.RecordedRequest
import okhttp3.Dns
import okhttp3.OkHttpClient
import okhttp3.tls.HandshakeCertificates
import okhttp3.tls.HeldCertificate
import okio.Buffer
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.io.ByteArrayOutputStream
import java.net.InetAddress
import java.util.concurrent.TimeUnit
import java.util.zip.GZIPOutputStream

@RunWith(AndroidJUnit4::class)
class SourceRepositoryTest {
    private val app get() = ApplicationProvider.getApplicationContext<TestApp>()
    private val db get() = app.container.db
    private val server = MockWebServer()
    private val routes = HashMap<String, () -> MockResponse>()
    private lateinit var repo: SourceRepository

    @Before fun start() {
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val key = request.url.queryParameter("action") ?: request.url.encodedPath
                return routes[key]?.invoke() ?: MockResponse(404)
            }
        }
        server.start()
        repo = SourceRepository(db, Http(OkHttpClient.Builder().callTimeout(3, TimeUnit.SECONDS).build()), app.container.box, app.contentResolver, { NOW })
    }
    @After fun stop() = server.close()

    private fun body(text: String) = MockResponse(body = text)
    private fun url(path: String) = server.url(path).toString()
    private fun xtream(remember: Boolean = true, path: String = "/tv/") = SourceInput("Zuhause", SourceType.XTREAM, SourceSecret(url(path), "nutzer/ä&", "p?ss#wort"), remember, true)
    private fun m3u(path: String = "/liste/test.m3u", epg: String? = null) = SourceInput("Liste", SourceType.M3U_URL, SourceSecret(listUrl = url(path), epgUrl = epg), true, true)
    private suspend fun failure(block: suspend () -> Unit): ErrorKind { try { block() } catch (e: SourceException) { return e.kind }; fail("Fehler erwartet"); error("") }

    private fun fullXtream() {
        routes["/tv/player_api.php"] = { body(fixture("xtream.json").reader().readText()) }
        routes["get_live_categories"] = { body("""[{"category_id":"1","category_name":"Nachrichten"},{"category_id":2,"category_name":"XXX"}]""") }
        routes["get_live_streams"] = { body("""[{"stream_id":10,"name":"Eins","category_id":"1","epg_channel_id":"demo.1","stream_icon":null},{"stream_id":"11","name":"Küste, Nord","category_id":1,"epg_channel_id":""},{"stream_id":12,"name":"Spät","category_id":"2","is_adult":"1"},{"name":"kaputt"}]""") }
        routes["get_vod_categories"] = { body("""[{"category_id":"5","category_name":"Action"}]""") }
        routes["get_vod_streams"] = { body("""{"0":{"stream_id":70,"name":"Film (2024)","category_id":"5","container_extension":"mkv","rating":"7.25"}}""") }
        routes["get_series_categories"] = { body("[]") }
        routes["get_series"] = { body("""[{"series_id":"90","name":"Serie","cover":"https://img.example/p?ss#wort/x.jpg","releaseDate":"2023-05-01"}]""") }
        routes["get_series_info"] = { body("""{"info":[],"episodes":{"2":[{"id":"902","episode_num":"1","title":"Serie - Neu","container_extension":"mp4","info":[]}],"1":[{"id":901,"episode_num":1,"title":"Start","info":{"duration_secs":2700}}]}}""") }
        routes["get_vod_info"] = { body("""{"info":{"plot":"Inhalt","duration_secs":"6720"},"movie_data":{"container_extension":"mp4"}}""") }
        routes["get_short_epg"] = { body("""{"epg_listings":[{"title":"QWJlbmQ=","description":"","start_timestamp":"${NOW / 1000 - 600}","stop_timestamp":"${NOW / 1000 + 600}"}]}""") }
        routes["/tv/xmltv.php"] = {
            val out = ByteArrayOutputStream(); GZIPOutputStream(out).use { fixture("programm.xml").copyTo(it) }
            MockResponse.Builder().body(Buffer().write(out.toByteArray())).build()
        }
    }

    @Test fun xtreamVollstaendig() = runBlocking {
        fullXtream()
        val stages = ArrayList<ImportStage>()
        val id = repo.createDraft(xtream()); repo.importContent(id) { stages += it }
        assertEquals(listOf(ImportStage.CONNECT, ImportStage.CHANNELS, ImportStage.VIDEOS), stages)
        assertEquals(2, repo.importEpg(id))
        repo.commit(id)
        val source = db.sources().get(id)!!
        assertEquals("Active", source.accountStatus); assertEquals(1801078920000L, source.expiresAt); assertEquals(1, source.skippedEntries)
        val counts = db.sources().observeCounts(id).first()
        assertEquals(listOf(3, 1, 1, 2), listOf(counts.live, counts.movies, counts.series, counts.withEpg))
        // XMLTV ohne tvg-id ueber den eindeutigen Namen
        assertEquals("demo.2", db.channels().find(id, "live:11", true)!!.epgKey)
        // Laufende Sendungen um 20:42 Uhr
        assertEquals(setOf("Abendprogramm", "Horizont"), db.programs().observeNow(id, NOW).first().map { it.title }.toSet())
        val film = db.media().get(id, "movie:70")!!
        assertEquals("Film", film.title); assertEquals("2024", film.year); assertEquals("7,3", film.rating)
        repo.loadDetails(film)
        assertEquals(112, db.media().get(id, "movie:70")!!.durationMin)
        val series = db.media().get(id, "series:90")!!
        assertNull("Bildadresse mit Kennwort darf nicht gespeichert werden", series.poster)
        repo.loadDetails(series)
        assertEquals(listOf(1 to 1, 2 to 1), db.media().episodes(id, "series:90").map { it.season to it.number })
        assertEquals("Neu", db.media().episodes(id, "series:90")[1].title)
    }

    @Test fun adressenKodierenZugangsdatenUndPfad() = runBlocking {
        fullXtream()
        val id = repo.createDraft(xtream()); repo.importContent(id)
        val urls = repo.urls(Playable.Live(db.channels().find(id, "live:10", true)!!), null)
        assertEquals(url("/tv/live/nutzer%2F%C3%A4&/p%3Fss%23wort/10.m3u8"), urls[0])
        assertTrue(urls[1].endsWith("/10.ts"))
        assertTrue(repo.urls(Playable.Movie(db.media().get(id, "movie:70")!!), null).single().endsWith("/70.mkv"))
        val request = server.takeRequest()
        assertEquals("nutzer/ä&", request.url.queryParameter("username")); assertEquals("p?ss#wort", request.url.queryParameter("password"))
    }

    @Test fun ohneMerkenKeineGespeichertenZugangsdaten() = runBlocking {
        fullXtream()
        val id = repo.createDraft(xtream(remember = false)); repo.importContent(id); repo.commit(id)
        assertNull(db.sources().get(id)!!.secret)
        assertNotNull(repo.secret(db.sources().get(id)!!))
        // Neuer Prozess: Geheimnis ist weg, Inhalte bleiben, neue Anmeldung wird verlangt.
        val fresh = SourceRepository(db, Http(), app.container.box, app.contentResolver, { NOW })
        assertEquals(ErrorKind.SECRET_MISSING, failure { fresh.importContent(id) })
        assertEquals(3, db.sources().observeCounts(id).first().live)
    }

    @Test fun datenbankEnthaeltKeineKlartextZugaenge() = runBlocking {
        fullXtream()
        val id = repo.createDraft(xtream()); repo.importContent(id); repo.importEpg(id)
        routes["/liste/test.m3u"] = { body("#EXTM3U\n#EXTINF:-1,A\nhttps://a.example/live/geheimuser/geheimpass/1.ts") }
        val list = repo.createDraft(m3u()); repo.importContent(list)
        for (table in listOf("sources", "channels", "media", "episodes", "programs")) db.openHelper.readableDatabase.query("SELECT * FROM $table").use { c ->
            while (c.moveToNext()) for (i in 0 until c.columnCount) {
                val text = if (c.getType(i) == android.database.Cursor.FIELD_TYPE_BLOB) String(c.getBlob(i)) else c.getString(i).orEmpty()
                for (secret in listOf("p?ss#wort", "nutzer/ä", "geheimpass", "geheimuser")) assertFalse("$table.${c.getColumnName(i)}", secret in text)
            }
        }
        assertEquals("https://a.example/live/geheimuser/geheimpass/1.ts", repo.urls(Playable.Live(db.channels().all(list).single()), null).single())
        assertFalse("geheim" in SourceSecret("geheim", "geheim", "geheim").toString())
    }

    @Test fun fehlerarten() = runBlocking {
        suspend fun check() = failure { repo.importContent(repo.createDraft(xtream())) }
        routes["/tv/player_api.php"] = { body("""{"user_info":{"auth":0}}""") }; assertEquals(ErrorKind.CREDENTIALS, check())
        routes["/tv/player_api.php"] = { MockResponse(403) }; assertEquals(ErrorKind.CREDENTIALS, check())
        routes["/tv/player_api.php"] = { MockResponse(500) }; assertEquals(ErrorKind.HTTP, check())
        routes["/tv/player_api.php"] = { body("<html>Hallo</html>") }; assertEquals(ErrorKind.BAD_RESPONSE, check())
        routes["/tv/player_api.php"] = { body("""{"user_info":{"auth":1,"status":"Active","exp_date":"${NOW / 1000 - 5}"}}""") }; assertEquals(ErrorKind.EXPIRED, check())
        routes["/tv/player_api.php"] = { body("""{"user_info":{"auth":1,"status":"Banned","exp_date":null}}""") }; assertEquals(ErrorKind.BLOCKED, check())
        routes["/tv/player_api.php"] = { body("""{"user_info":{"auth":1,"status":"Active"}}""") }
        for (a in listOf("get_live_streams", "get_vod_streams", "get_series")) routes[a] = { body("[]") }
        assertEquals(ErrorKind.EMPTY, check())
        routes["/tv/player_api.php"] = { MockResponse.Builder().headersDelay(5, TimeUnit.SECONDS).build() }; assertEquals(ErrorKind.TIMEOUT, check())
    }

    @Test fun unverschluesseltNurMitErlaubnis() = runBlocking {
        routes["/liste/test.m3u"] = { body(fixture("demo.m3u").reader().readText()) }
        val input = m3u().let { SourceInput(it.name, it.type, it.secret, true, false) }
        assertEquals(ErrorKind.INSECURE, failure { repo.importContent(repo.createDraft(input)) })
        assertEquals("Es darf keine Anfrage gesendet werden", 0, server.requestCount)
    }

    @Test fun tlsWirdGeprueftUndHerabstufungBlockiert() = runBlocking {
        val held = HeldCertificate.Builder().addSubjectAlternativeName("localhost").build()
        MockWebServer().use { tls ->
            tls.useHttps(HandshakeCertificates.Builder().heldCertificate(held).build().sslSocketFactory()); tls.start()
            tls.enqueue(MockResponse(body = "#EXTM3U"))
            fun input(u: String) = SourceInput("T", SourceType.M3U_URL, SourceSecret(listUrl = u), true, false)
            assertEquals(ErrorKind.TLS, failure { repo.importContent(repo.createDraft(input(tls.url("/a.m3u").newBuilder().host("localhost").build().toString()))) })
            // Mehrere Adressen, von denen die erste nicht antwortet: Die eigentliche Ursache muss sichtbar bleiben.
            val dual = object : Dns { override fun lookup(hostname: String) = listOf(InetAddress.getByName("127.0.0.77"), InetAddress.getByName("127.0.0.1")) }
            val twoAddresses = SourceRepository(db, Http(OkHttpClient.Builder().dns(dual).build()), app.container.box, app.contentResolver, { NOW })
            assertEquals(ErrorKind.TLS, failure { twoAddresses.importContent(twoAddresses.createDraft(input(tls.url("/a.m3u").newBuilder().host("localhost").build().toString()))) })
            // Vertrauenswuerdiger Server leitet auf http weiter
            val trust = HandshakeCertificates.Builder().addTrustedCertificate(held.certificate).build()
            val trusting = SourceRepository(db, Http(OkHttpClient.Builder().sslSocketFactory(trust.sslSocketFactory(), trust.trustManager).build()), app.container.box, app.contentResolver, { NOW })
            tls.enqueue(MockResponse.Builder().code(302).addHeader("Location", url("/liste/test.m3u")).build())
            tls.dispatcher.peek()
            val before = server.requestCount
            val kinds = (1..2).map { runCatching { trusting.importContent(trusting.createDraft(input(tls.url("/a.m3u").newBuilder().host("localhost").build().toString()))) }.exceptionOrNull() }.map { (it as? SourceException)?.kind }
            assertTrue(kinds.toString(), ErrorKind.INSECURE in kinds)
            assertEquals(before, server.requestCount)
        }
    }

    @Test fun fehlgeschlageneAktualisierungErhaeltDenStand() = runBlocking {
        routes["/liste/test.m3u"] = { body(fixture("demo.m3u").reader().readText()) }
        routes["/epg.xml"] = { body(fixture("programm.xml").reader().readText()) }
        val id = repo.createDraft(m3u(epg = url("/epg.xml"))); repo.importContent(id); repo.importEpg(id); repo.commit(id)
        val before = db.channels().all(id)
        assertEquals(listOf("demo.1", "demo.2", null), before.map { it.epgKey })
        routes["/liste/test.m3u"] = { body("<html>Wartung</html>") }; routes["/epg.xml"] = { body("<tv><programme start=\"20261230") }
        assertEquals(ErrorKind.BAD_FILE, failure { repo.refresh(id) })
        assertEquals(ErrorKind.BAD_FILE, failure { repo.importEpg(id) })
        assertEquals(before, db.channels().all(id))
        assertEquals(2, db.programs().observeNow(id, NOW).first().size)
        assertEquals("BAD_FILE", db.sources().get(id)!!.lastError)
        // Halbfertige EPG-Daten werden entfernt
        db.openHelper.readableDatabase.query("SELECT COUNT(DISTINCT generation) FROM programs").use { it.moveToFirst(); assertEquals(1, it.getInt(0)) }
    }

    @Test fun hlsManifestErgibtEinenSender() = runBlocking {
        routes["/s/segmente.m3u8"] = { body(fixture("segmente.m3u8").reader().readText()) }
        val id = repo.createDraft(m3u("/s/segmente.m3u8")); repo.importContent(id)
        assertEquals(listOf("Liste"), db.channels().all(id).map { it.name })
    }

    @Test fun quellenSindGetrenntUndErsetzenBewahrtNutzerdaten() = runBlocking {
        routes["/liste/test.m3u"] = { body(fixture("demo.m3u").reader().readText()) }
        val a = repo.createDraft(m3u()); repo.importContent(a); repo.commit(a)
        val b = repo.createDraft(m3u()); repo.importContent(b); repo.commit(b)
        val key = db.channels().all(a)[1].key
        repo.setFavorites(a, listOf(key))
        db.user().saveProgress(ProgressEntity(a, "movie:x", "movie:x", 5, 10, false, 1))
        assertEquals(listOf(key), db.user().observeMarks(a, "favorite").first()); assertTrue(db.user().observeMarks(b, "favorite").first().isEmpty())
        // Abgebrochener Wechsel laesst die Quelle unberuehrt
        val cancelled = repo.createDraft(m3u()); repo.importContent(cancelled); repo.discard(cancelled)
        assertEquals(3, db.channels().all(a).size)
        // Bearbeitete Quelle ersetzt Inhalte, behaelt Kennung, Favoriten und Fortschritt
        val draft = repo.createDraft(SourceInput("Neu", SourceType.M3U_URL, m3u().secret, true, true)); repo.importContent(draft)
        assertEquals(a, repo.commit(draft, a))
        assertEquals("Neu", db.sources().get(a)!!.name); assertNull(db.sources().get(draft))
        assertEquals(listOf(key), db.user().observeMarks(a, "favorite").first()); assertNotNull(db.channels().find(a, key, true)); assertEquals(5L, db.user().progress(a, "movie:x")!!.positionMs)
        repo.delete(a)
        assertTrue(db.channels().all(a).isEmpty()); assertEquals(3, db.channels().all(b).size)
    }

    @Test fun zweiKontenMitGleichenNummernBleibenGetrennt() = runBlocking {
        fullXtream()
        val a = repo.createDraft(xtream()); repo.importContent(a); repo.commit(a)
        val b = repo.createDraft(SourceInput("Zweites", SourceType.XTREAM, SourceSecret(url("/tv/"), "zweiter", "anders"), true, true)); repo.importContent(b); repo.commit(b)
        assertEquals(listOf(a, b), db.sources().all().map { it.id })
        // Gleicher Schluessel, aber jedes Konto spielt mit den eigenen Zugangsdaten
        val urls = listOf(a, b).map { repo.urls(Playable.Live(db.channels().find(it, "live:10", true)!!), null)[0] }
        assertTrue(urls[0], "/live/nutzer%2F%C3%A4&/" in urls[0]); assertTrue(urls[1], "/live/zweiter/anders/10." in urls[1])
        db.user().mark(MarkEntity(a, MarkEntity.HIDDEN, "live:10", 1))
        assertEquals(2, db.channels().observe(a, true).first().size); assertEquals(3, db.channels().observe(b, true).first().size)
        repo.delete(a); assertEquals(3, db.channels().all(b).size)
    }

    @Test fun ausgeblendetesFehltInListenUndUeberstehtAktualisierung() = runBlocking {
        fullXtream()
        val id = repo.createDraft(xtream()); repo.importContent(id); repo.commit(id)
        suspend fun live() = db.channels().observe(id, true).first().map { it.key }
        db.user().mark(MarkEntity(id, MarkEntity.HIDDEN, "live:10", 1))
        assertEquals(listOf("live:11", "live:12"), live())
        assertTrue(db.channels().search(id, "*Eins*", "*", "*", true).isEmpty())
        db.channels().addHistory(ChannelHistoryEntity(id, "live:10", 5)); assertNull(db.channels().lastWatched(id, true))
        assertNotNull("Erinnerungen und Favoriten bleiben abspielbar", db.channels().find(id, "live:10", true))
        db.user().mark(MarkEntity(id, MarkEntity.HIDDEN_CATEGORY, "LIVE|XXX", 1)); assertEquals(listOf("live:11"), live())
        repo.importContent(id); assertEquals(listOf("live:11"), live())
        // Verwaltung zeigt alles, aber nichts, was der Jugendschutz sperrt
        assertEquals(3, db.channels().observeAllowed(id, true).first().size); assertEquals(2, db.channels().observeAllowed(id, false).first().size)
        assertEquals(listOf("Nachrichten"), db.channels().observeAllCategories(id, false).first().map { it.name })
        // Gleichnamige Kategorien anderer Bereiche sind unabhaengig
        db.user().mark(MarkEntity(id, MarkEntity.HIDDEN_CATEGORY, "LIVE|Action", 1)); assertEquals(1, db.media().observeCategories(id, MediaKind.MOVIE, true).first().size)
        db.user().mark(MarkEntity(id, MarkEntity.HIDDEN_CATEGORY, "MOVIE|Action", 1))
        assertTrue(db.media().observeCategories(id, MediaKind.MOVIE, true).first().isEmpty()); assertTrue(db.media().search(id, MediaKind.MOVIE, "*Film*", "*", "*", "*", true).isEmpty())
        db.user().unmark(id, MarkEntity.HIDDEN, "live:10"); assertEquals(listOf("live:10", "live:11"), live())
    }

    @Test fun jugendschutzGiltInAllenAbfragen() = runBlocking {
        fullXtream()
        val id = repo.createDraft(xtream()); repo.importContent(id)
        db.user().lock(LockEntity(id, "Action"))
        db.user().saveProgress(ProgressEntity(id, "movie:70", "movie:70", 5000, 10000, false, 1))
        assertEquals(listOf("Eins", "Küste, Nord"), db.channels().observe(id, false).first().map { it.name })
        assertNull(db.channels().find(id, "live:12", false)); assertNotNull(db.channels().find(id, "live:12", true))
        assertTrue(db.channels().search(id, "*Sp*", "*", "*", false).isEmpty())
        assertTrue(db.media().search(id, MediaKind.MOVIE, "*Film*", "*", "*", "*", false).isEmpty()); assertEquals(1, db.media().search(id, MediaKind.MOVIE, "*Film*", "*", "*", "*", true).size)
        assertTrue(db.user().observeContinue(id, false).first().isEmpty()); assertEquals(1, db.user().observeContinue(id, true).first().size)
        assertNull(db.media().observe(id, "movie:70", false).first())
        assertTrue(db.media().observeCategories(id, MediaKind.MOVIE, false).first().isEmpty())
    }

    @Test fun kurzvorschauOhneXmltv() = runBlocking {
        fullXtream(); routes.remove("/tv/xmltv.php")
        val id = repo.createDraft(xtream()); repo.importContent(id)
        assertEquals(ErrorKind.HTTP, failure { repo.importEpg(id) })
        repo.loadShortEpg(db.channels().find(id, "live:11", true)!!)
        assertEquals("Abend", db.programs().observeNow(id, NOW).first().single().title)
        assertEquals("Klartext", XtreamClient.decode("Klartext")); assertEquals("Köln", XtreamClient.decode("S8O2bG4="))
    }

    @Test fun demoIstGetrenntUndVollstaendig() = runBlocking {
        val id = repo.openDemo("Demomodus")
        assertEquals(SourceType.DEMO, db.sources().get(id)!!.type)
        assertEquals(9, db.programs().observeNow(id, NOW).first().size)
        for (c in db.channels().all(id)) app.assets.open(repo.urls(Playable.Live(c), null).single().removePrefix("asset:///")).close()
        assertEquals(id, repo.openDemo("Demomodus"))
        assertEquals(2, db.user().observeContinue(id, false).first().size)
        assertArrayEquals(arrayOf("Kaltwasser", "Orbit 9"), db.user().observeContinue(id, false).first().map { it.media.title }.toTypedArray())
    }
}
