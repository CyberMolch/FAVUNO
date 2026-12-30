package app.favuno.player

import androidx.test.ext.junit.runners.AndroidJUnit4
import app.favuno.player.data.net.ErrorKind
import app.favuno.player.data.net.LimitedInputStream
import app.favuno.player.data.net.SizeLimitException
import app.favuno.player.data.net.SourceException
import app.favuno.player.data.net.maybeGunzip
import app.favuno.player.data.parser.EpgMatcher
import app.favuno.player.data.parser.XmltvParser
import app.favuno.player.data.parser.XmltvProgram
import app.favuno.player.ui.Formats
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Test
import org.junit.runner.RunWith
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.time.LocalDate
import java.time.ZoneId
import java.util.zip.GZIPOutputStream

@RunWith(AndroidJUnit4::class)
class XmltvParserTest {
    private fun read(input: InputStream): Pair<Map<String, List<String>>, List<XmltvProgram>> {
        val channels = HashMap<String, List<String>>(); val programs = ArrayList<XmltvProgram>()
        XmltvParser.parse(input, { id, n -> channels[id] = n }, { programs += it })
        return channels to programs
    }

    @Test fun mitgelieferterProgrammfuehrer() {
        val (channels, programs) = read(fixture("programm.xml"))
        assertEquals(setOf("demo.1", "demo.2"), channels.keys)
        assertEquals(3, programs.size)
        val now = programs.filter { NOW >= it.start && NOW < it.stop }.map { it.title }.toSet()
        assertEquals(setOf("Abendprogramm", "Horizont"), now)
        // Um 21:00 Uhr endet „Abendprogramm" exklusiv, „Spätjournal" beginnt.
        val nine = programs.first { it.title == "Spätjournal" }.start
        assertEquals(setOf("Spätjournal", "Horizont"), programs.filter { nine >= it.start && nine < it.stop }.map { it.title }.toSet())
    }

    @Test fun zeitversatz() {
        val utc = XmltvParser.parseTime("20261230191500 +0000")
        assertEquals(utc, XmltvParser.parseTime("20261230201500 +0100"))
        assertEquals(utc, XmltvParser.parseTime("20261230141500 -0500"))
        assertEquals(utc, XmltvParser.parseTime("20261231004500 +0530"))
        assertEquals(utc, XmltvParser.parseTime("202612301915"))
        assertNull(XmltvParser.parseTime("kaputt"))
        assertNull(XmltvParser.parseTime("20261350999999 +0100"))
    }

    @Test fun sommerzeitwechsel() {
        val zone = ZoneId.of("Europe/Berlin")
        // 28.03.2027: 02:00 Uhr springt auf 03:00 Uhr. Eine Stunde echte Dauer.
        val a = XmltvParser.parseTime("20270328013000 +0100")!!; val b = XmltvParser.parseTime("20270328033000 +0200")!!
        assertEquals(3_600_000L, b - a)
        assertEquals("01:30", Formats.time(a, zone)); assertEquals("03:30", Formats.time(b, zone))
        fun hours(d: LocalDate) = (Formats.dayStart(d.plusDays(1), zone) - Formats.dayStart(d, zone)) / 3_600_000
        assertEquals(23, hours(LocalDate.of(2027, 3, 28))); assertEquals(25, hours(LocalDate.of(2027, 10, 31))); assertEquals(24, hours(LocalDate.of(2027, 7, 1)))
    }

    @Test fun gzipUndGroessenlimit() {
        val out = ByteArrayOutputStream(); GZIPOutputStream(out).use { fixture("programm.xml").copyTo(it) }
        assertEquals(3, read(out.toByteArray().inputStream().maybeGunzip()).second.size)
        assertThrows(SizeLimitException::class.java) { LimitedInputStream(ByteArray(2000).inputStream(), 1000).readBytes() }
    }

    @Test fun externeEntitaetenWerdenNichtAufgeloest() {
        val xml = """<?xml version="1.0"?><!DOCTYPE tv [<!ENTITY x SYSTEM "file:///etc/hosts"><!ENTITY y "yy">]><tv><programme start="20261230201500 +0100" stop="20261230210000 +0100" channel="a"><title>&x;&y;Titel</title></programme></tv>"""
        val titles = try { read(xml.byteInputStream()).second.map { it.title } } catch (_: SourceException) { emptyList() }
        assertFalse(titles.any { "localhost" in it || "yy" in it })
    }

    @Test fun fehlendesEndeUndDefekteDaten() {
        val (_, p) = read("""<tv><programme start="20261230200000 +0100" channel="a"><title>Eins</title></programme><programme start="20261230203000 +0100" channel="a"><title>Zwei</title></programme><programme start="x" channel="a"><title>Weg</title></programme><programme start="20261230203000 +0100" channel="b"/></tv>""".byteInputStream())
        assertEquals(listOf("Eins", "Zwei"), p.map { it.title })
        assertEquals(30 * 60_000L, p[0].stop - p[0].start)
        assertEquals(ErrorKind.BAD_FILE, assertThrows(SourceException::class.java) { read("<html></html>".byteInputStream()) }.kind)
        assertEquals(ErrorKind.BAD_FILE, assertThrows(SourceException::class.java) { read("<tv><programme".byteInputStream()) }.kind)
    }

    @Test fun zuordnungNurWennEindeutig() {
        val m = EpgMatcher(listOf(EpgMatcher.Candidate("1", "ID.eins", listOf("Eins HD")), EpgMatcher.Candidate("2", null, listOf("Zwei HD")), EpgMatcher.Candidate("3", null, listOf("Drei")), EpgMatcher.Candidate("4", null, listOf("Vier")), EpgMatcher.Candidate("5", null, listOf("Vier"))))
        m.channel("id.EINS", listOf("Ganz anders")); m.channel("z", listOf("zwei")); m.channel("d1", listOf("Drei")); m.channel("d2", listOf("Drei")); m.channel("v", listOf("Vier"))
        assertEquals(mapOf("1" to "id.EINS", "2" to "z"), m.resolve(emptySet()))
    }
}
