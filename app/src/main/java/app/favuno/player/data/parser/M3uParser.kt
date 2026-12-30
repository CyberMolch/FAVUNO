package app.favuno.player.data.parser

import app.favuno.player.data.net.ErrorKind
import app.favuno.player.data.net.SourceException
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import java.io.BufferedReader
import java.io.InputStream

data class M3uEntry(val name: String, val url: String, val tvgId: String?, val tvgName: String?, val logo: String?, val group: String?)

sealed interface M3uResult {
    data class Playlist(val entries: List<M3uEntry>, val epgUrl: String?, val skipped: Int) : M3uResult
    /** Einzelner HLS-Stream. Seine Segmente sind keine Sender. */
    data object HlsManifest : M3uResult
}

/**
 * Liest M3U und M3U8. Anweisungen wie #EXTVLCOPT, #KODIPROP oder „|Header=…" an Adressen werden
 * absichtlich ignoriert, weil die Liste nicht vertrauenswuerdig ist. Erlaubt sind nur http und https.
 */
object M3uParser {
    private val HLS_TAGS = listOf("#EXT-X-TARGETDURATION", "#EXT-X-STREAM-INF", "#EXT-X-MEDIA-SEQUENCE", "#EXT-X-MEDIA:", "#EXT-X-I-FRAME", "#EXT-X-PLAYLIST-TYPE")
    private const val MAX_LINE = 64 * 1024
    private const val MAX_ENTRIES = 300_000

    fun parse(input: InputStream, base: HttpUrl?): M3uResult {
        val reader = input.reader(Charsets.UTF_8).buffered(64 * 1024)
        val entries = ArrayList<M3uEntry>()
        var epgUrl: String? = null
        var header = false
        var skipped = 0
        var first = true
        var info: Pair<Map<String, String>, String>? = null
        var group: String? = null
        while (true) {
            var line = reader.boundedLine() ?: break
            if (first) { line = line.removePrefix("\uFEFF"); first = false }
            line = line.trim()
            when {
                line.isEmpty() -> Unit
                line.startsWith("#EXTM3U", true) -> {
                    header = true
                    val attrs = attributes(line.substring(7))
                    epgUrl = (attrs["x-tvg-url"] ?: attrs["url-tvg"] ?: attrs["tvg-url"])
                        ?.split(',')?.firstNotNullOfOrNull { resolve(it.trim(), base) }
                }
                HLS_TAGS.any { line.startsWith(it, true) } -> return M3uResult.HlsManifest
                line.startsWith("#EXTINF:", true) -> {
                    if (info != null) skipped++
                    info = extInf(line.substring(8))
                }
                line.startsWith("#EXTGRP:", true) -> group = line.substring(8).trim().ifEmpty { null }
                line.startsWith("#") -> Unit
                info != null || header || line.startsWith("http://", true) || line.startsWith("https://", true) -> {
                    val url = resolve(line.substringBefore('|').trim(), base)
                    val (attrs, title) = info ?: (emptyMap<String, String>() to "")
                    val name = title.ifEmpty { attrs["tvg-name"].orEmpty() }.ifEmpty { if (info == null) line.substringBefore('?').substringAfterLast('/').substringBeforeLast('.') else "" }
                    if (url == null || name.isEmpty()) skipped++
                    else entries += M3uEntry(name, url, attrs["tvg-id"].orNull(), attrs["tvg-name"].orNull(), attrs["tvg-logo"].orNull(), attrs["group-title"].orNull() ?: group)
                    info = null
                    if (entries.size > MAX_ENTRIES) throw SourceException(ErrorKind.TOO_LARGE)
                }
            }
        }
        if (info != null) skipped++
        if (entries.isEmpty() && !header) throw SourceException(ErrorKind.BAD_FILE)
        if (entries.isEmpty()) throw SourceException(ErrorKind.EMPTY)
        return M3uResult.Playlist(entries, epgUrl, skipped)
    }

    /** Nur http/https. Relative Adressen benoetigen die Adresse der Liste. */
    private fun resolve(text: String, base: HttpUrl?): String? {
        if (text.isEmpty()) return null
        return (if (Regex("^[A-Za-z][A-Za-z0-9+.-]*:.*").matches(text)) text.toHttpUrlOrNull() else base?.resolve(text))?.toString()
    }

    private fun extInf(text: String): Pair<Map<String, String>, String> {
        var quoted = false
        var comma = -1
        for (i in text.indices) {
            if (text[i] == '"') quoted = !quoted
            if (text[i] == ',' && !quoted) { comma = i; break }
        }
        // Bei unpaarigen Anfuehrungszeichen gilt das letzte Komma.
        if (comma < 0) comma = text.lastIndexOf(',')
        return if (comma < 0) attributes(text) to "" else attributes(text.substring(0, comma)) to text.substring(comma + 1).trim()
    }

    private val ATTRIBUTE = Regex("([A-Za-z0-9_-]+)=(?:\"([^\"]*)\"|([^\\s\",]+))")
    private fun attributes(text: String) = ATTRIBUTE.findAll(text).associate { m ->
        m.groupValues[1].lowercase() to m.groupValues[2].ifEmpty { m.groupValues[3] }.trim()
    }

    private fun String?.orNull() = this?.takeIf { it.isNotBlank() }

    private fun BufferedReader.boundedLine(): String? {
        val sb = StringBuilder()
        while (true) {
            val c = read()
            if (c < 0) return if (sb.isEmpty()) null else sb.toString()
            if (c == '\n'.code) return sb.toString()
            if (c == '\r'.code) {
                mark(1)
                if (read() != '\n'.code) reset()
                return sb.toString()
            }
            if (sb.length < MAX_LINE) sb.append(c.toChar())
        }
    }
}
