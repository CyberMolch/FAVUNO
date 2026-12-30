package app.favuno.player.data.parser

import android.util.Xml
import app.favuno.player.data.net.ErrorKind
import app.favuno.player.data.net.SourceException
import org.xmlpull.v1.XmlPullParser
import org.xmlpull.v1.XmlPullParserException
import java.io.InputStream
import java.time.LocalDateTime
import java.time.ZoneOffset

data class XmltvProgram(val channel: String, val start: Long, val stop: Long, val title: String, val subtitle: String?, val description: String?, val image: String?)

/**
 * Streaming-Parser fuer XMLTV. DOCTYPE-Verarbeitung bleibt aus, dadurch werden weder externe noch
 * selbst definierte Entitaeten aufgeloest.
 */
object XmltvParser {
    private const val MAX_TEXT = 4000
    private const val FALLBACK_DURATION = 60 * 60_000L

    fun parse(input: InputStream, onChannel: (id: String, names: List<String>) -> Unit, onProgram: (XmltvProgram) -> Unit) {
        val parser = Xml.newPullParser()
        parser.setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES, false)
        runCatching { parser.setFeature(XmlPullParser.FEATURE_PROCESS_DOCDECL, false) }
        // Sendungen ohne Ende warten auf den Beginn der naechsten Sendung desselben Kanals.
        val open = HashMap<String, XmltvProgram>()
        var root = false
        try {
            parser.setInput(input, null)
            while (parser.next() != XmlPullParser.END_DOCUMENT) {
                if (parser.eventType != XmlPullParser.START_TAG) continue
                when (parser.name) {
                    "tv" -> root = true
                    "channel" -> readChannel(parser)?.let { onChannel(it.first, it.second) }
                    "programme" -> readProgram(parser)?.let { p ->
                        open.remove(p.channel)?.let { if (p.start > it.start) onProgram(it.copy(stop = minOf(p.start, it.start + 6 * FALLBACK_DURATION))) }
                        if (p.stop > p.start) onProgram(p) else open[p.channel] = p
                    }
                }
            }
        } catch (e: XmlPullParserException) {
            throw SourceException(ErrorKind.BAD_FILE, cause = e)
        }
        if (!root) throw SourceException(ErrorKind.BAD_FILE)
        open.values.forEach { onProgram(it.copy(stop = it.start + FALLBACK_DURATION)) }
    }

    private fun readChannel(p: XmlPullParser): Pair<String, List<String>>? {
        val id = p.getAttributeValue(null, "id")?.trim()
        val names = ArrayList<String>()
        children(p) { if (p.name == "display-name") names += text(p) else skip(p) }
        return id?.takeIf { it.isNotEmpty() }?.let { it to names.filter(String::isNotEmpty) }
    }

    private fun readProgram(p: XmlPullParser): XmltvProgram? {
        val channel = p.getAttributeValue(null, "channel")?.trim()
        val start = p.getAttributeValue(null, "start")?.let(::parseTime)
        val stop = p.getAttributeValue(null, "stop")?.let(::parseTime)
        var title: String? = null; var titleDe: String? = null; var sub: String? = null; var desc: String? = null; var image: String? = null
        children(p) {
            when (p.name) {
                "title" -> { val de = p.getAttributeValue(null, "lang")?.startsWith("de", true) == true; val t = text(p); if (de && titleDe == null) titleDe = t; if (title == null) title = t }
                "sub-title" -> { val t = text(p); if (sub == null) sub = t }
                "desc" -> { val t = text(p); if (desc == null) desc = t }
                "icon" -> { if (image == null) image = p.getAttributeValue(null, "src"); skip(p) }
                else -> skip(p)
            }
        }
        val name = (titleDe ?: title)?.takeIf { it.isNotBlank() }
        if (channel.isNullOrEmpty() || start == null || name == null) return null
        return XmltvProgram(channel, start, stop ?: 0, name, sub?.ifBlank { null }, desc?.ifBlank { null }, image?.takeIf { it.startsWith("http") })
    }

    private inline fun children(p: XmlPullParser, onTag: () -> Unit) {
        val depth = p.depth
        while (true) {
            val e = p.next()
            if (e == XmlPullParser.END_DOCUMENT || (e == XmlPullParser.END_TAG && p.depth == depth)) return
            if (e == XmlPullParser.START_TAG) onTag()
        }
    }

    private fun text(p: XmlPullParser): String {
        val depth = p.depth
        val sb = StringBuilder()
        while (true) {
            when (p.next()) {
                XmlPullParser.TEXT -> if (sb.length < MAX_TEXT) sb.append(p.text, 0, minOf(p.text.length, MAX_TEXT - sb.length))
                XmlPullParser.END_TAG -> if (p.depth == depth) return sb.toString().trim()
                XmlPullParser.END_DOCUMENT -> return sb.toString().trim()
            }
        }
    }

    private fun skip(p: XmlPullParser) {
        val depth = p.depth
        while (true) { val e = p.next(); if (e == XmlPullParser.END_DOCUMENT || (e == XmlPullParser.END_TAG && p.depth == depth)) return }
    }

    private val OFFSET = Regex("([+-])(\\d{2}):?(\\d{2})")

    /** XMLTV-Zeit „yyyyMMddHHmmss +0100". Ohne Versatz gilt laut Format UTC. Ergebnis in Millisekunden seit 1970. */
    fun parseTime(value: String): Long? {
        val text = value.trim()
        val digits = text.takeWhile { it.isDigit() }
        if (digits.length < 8) return null
        val d = digits.padEnd(14, '0')
        return runCatching {
            val local = LocalDateTime.of(d.substring(0, 4).toInt(), d.substring(4, 6).toInt(), d.substring(6, 8).toInt(), d.substring(8, 10).toInt(), d.substring(10, 12).toInt(), d.substring(12, 14).toInt())
            val m = OFFSET.find(text, digits.length)
            val offset = if (m == null) ZoneOffset.UTC else {
                val sign = if (m.groupValues[1] == "-") -1 else 1
                ZoneOffset.ofHoursMinutes(sign * m.groupValues[2].toInt(), sign * m.groupValues[3].toInt())
            }
            local.toInstant(offset).toEpochMilli()
        }.getOrNull()
    }
}

/** Ordnet Listensendern XMLTV-Kanaele zu: zuerst ueber tvg-id, sonst nur ueber eindeutige Namen. */
class EpgMatcher(channels: List<Candidate>) {
    data class Candidate(val key: String, val tvgId: String?, val names: List<String>)

    private val byId = channels.filter { !it.tvgId.isNullOrBlank() }.groupBy { it.tvgId!!.lowercase() }
    private val openByName = HashMap<String, MutableSet<String>>().apply {
        channels.forEach { c -> c.names.map(::normalize).filter(String::isNotEmpty).toSet().forEach { getOrPut(it) { HashSet() }.add(c.key) } }
    }
    private val nameOwners = HashMap<String, MutableSet<String>>()
    private val xmlIds = HashMap<String, String>()

    fun channel(id: String, names: List<String>) {
        xmlIds.putIfAbsent(id.lowercase(), id)
        names.map(::normalize).filter(String::isNotEmpty).forEach { nameOwners.getOrPut(it) { HashSet() }.add(id) }
    }

    /** Ergebnis: Senderschluessel -> XMLTV-Kennung. */
    fun resolve(programChannels: Set<String>): Map<String, String> {
        programChannels.forEach { xmlIds.putIfAbsent(it.lowercase(), it) }
        val result = HashMap<String, String>()
        byId.forEach { (id, list) -> xmlIds[id]?.let { xml -> list.forEach { result[it.key] = xml } } }
        openByName.forEach { (name, keys) ->
            val owner = nameOwners[name]?.singleOrNull() ?: return@forEach
            keys.filter { it !in result }.singleOrNull()?.let { result[it] = owner }
        }
        return result
    }

    companion object {
        fun normalize(name: String) = name.lowercase().replace(Regex("\\b(hd|fhd|uhd|sd|4k|hevc|h265)\\b"), " ").filter { it.isLetterOrDigit() || it == '+' }
    }
}
