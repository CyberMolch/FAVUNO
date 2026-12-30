package app.favuno.player.data.xtream

import android.util.Base64
import android.util.JsonReader
import android.util.JsonToken
import app.favuno.player.data.net.ErrorKind
import app.favuno.player.data.net.Http
import app.favuno.player.data.net.LimitedInputStream
import app.favuno.player.data.net.SourceException
import app.favuno.player.data.net.maybeGunzip
import app.favuno.player.domain.Account
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import java.io.EOFException
import java.io.InputStream

typealias Json = Map<String, Any?>

/** Anbieter liefern Zahlen, Strings, null und leere Arrays gemischt. Diese Helfer gleichen das aus. */
fun Json.text(vararg keys: String): String? = keys.firstNotNullOfOrNull { k -> (this[k] as? String)?.trim()?.takeIf { it.isNotEmpty() && it != "null" } }
fun Json.int(vararg keys: String): Int? = text(*keys)?.toDoubleOrNull()?.toInt()
fun Json.long(vararg keys: String): Long? = text(*keys)?.toDoubleOrNull()?.toLong()
@Suppress("UNCHECKED_CAST") fun Json.obj(key: String): Json? = this[key] as? Json
@Suppress("UNCHECKED_CAST") private fun Any?.asObjects(): List<Json> = when (this) {
    is List<*> -> filterIsInstance<Map<*, *>>() as List<Json>
    is Map<*, *> -> values.filterIsInstance<Map<*, *>>() as List<Json>
    else -> emptyList()
}
fun Json.objects(key: String): List<Json> = this[key].asObjects()

data class XtreamEpg(val start: Long, val stop: Long, val title: String, val description: String?)

class XtreamClient(private val http: Http, server: String, private val username: String, private val password: String, private val allowInsecure: Boolean) {
    private val base: HttpUrl = server.toHttpUrl()

    private fun api(action: String?, vararg extra: Pair<String, String>): HttpUrl = base.newBuilder().addPathSegment("player_api.php")
        .addQueryParameter("username", username).addQueryParameter("password", password)
        .apply { if (action != null) addQueryParameter("action", action); extra.forEach { (k, v) -> addQueryParameter(k, v) } }.build()

    val xmltvUrl: HttpUrl get() = base.newBuilder().addPathSegment("xmltv.php").addQueryParameter("username", username).addQueryParameter("password", password).build()

    fun liveUrl(streamId: String, hls: Boolean) = media("live", "$streamId.${if (hls) "m3u8" else "ts"}")
    fun movieUrl(streamId: String, extension: String) = media("movie", "$streamId.$extension")
    fun episodeUrl(episodeId: String, extension: String) = media("series", "$episodeId.$extension")
    private fun media(kind: String, file: String) =
        base.newBuilder().addPathSegment(kind).addPathSegment(username).addPathSegment(password).addPathSegment(file).build().toString()

    suspend fun account(): Account {
        val root = http.get(api(null), allowInsecure) { readObject(it) }
        val user = root.obj("user_info") ?: throw SourceException(ErrorKind.BAD_RESPONSE)
        if (user.text("auth") == "0" || (user.text("auth") == null && user.text("status") == null)) throw SourceException(ErrorKind.CREDENTIALS)
        val formats = (user["allowed_output_formats"] as? List<*>)?.filterIsInstance<String>()?.map { it.lowercase() }.orEmpty()
        return Account(
            status = user.text("status"), expiresAt = Account.parseExpiry(user.text("exp_date")),
            maxConnections = user.int("max_connections"),
            hlsAllowed = formats.isEmpty() || "m3u8" in formats, tsAllowed = formats.isEmpty() || "ts" in formats,
        )
    }

    suspend fun categories(action: String): Map<String, String> =
        list(api(action)) { o -> o.text("category_id")?.let { it to (o.text("category_name") ?: it) } }.toMap(LinkedHashMap())

    suspend fun <T : Any> streams(action: String, map: (Json) -> T?): List<T> = list(api(action), map)

    suspend fun vodInfo(id: String): Json = http.get(api("get_vod_info", "vod_id" to id), allowInsecure) { readObject(it) }
    suspend fun seriesInfo(id: String): Json = http.get(api("get_series_info", "series_id" to id), allowInsecure) { readObject(it) }

    suspend fun shortEpg(streamId: String): List<XtreamEpg> =
        http.get(api("get_short_epg", "stream_id" to streamId, "limit" to "12"), allowInsecure) { readObject(it) }.objects("epg_listings").mapNotNull { o ->
            val start = o.long("start_timestamp") ?: return@mapNotNull null
            val stop = o.long("stop_timestamp", "end_timestamp") ?: return@mapNotNull null
            val title = decode(o.text("title")) ?: return@mapNotNull null
            if (stop > start) XtreamEpg(start * 1000, stop * 1000, title, decode(o.text("description"))) else null
        }

    private suspend fun <T : Any> list(url: HttpUrl, map: (Json) -> T?): List<T> = http.get(url, allowInsecure) { stream ->
        val out = ArrayList<T>()
        parse(stream) { r ->
            when (r.peek()) {
                JsonToken.BEGIN_ARRAY -> { r.beginArray(); while (r.hasNext()) (readValue(r) as? Map<*, *>)?.let { add(out, it, map) }; r.endArray() }
                JsonToken.BEGIN_OBJECT -> { r.beginObject(); while (r.hasNext()) { r.nextName(); (readValue(r) as? Map<*, *>)?.let { add(out, it, map) } }; r.endObject() }
                else -> r.skipValue()
            }
        }
        out
    }

    @Suppress("UNCHECKED_CAST") private fun <T : Any> add(out: MutableList<T>, o: Map<*, *>, map: (Json) -> T?) { map(o as Json)?.let { out += it } }

    companion object {
        private const val MAX_JSON = 300L * 1024 * 1024

        private fun <T> parse(stream: InputStream, block: (JsonReader) -> T): T = try {
            JsonReader(LimitedInputStream(stream.maybeGunzip(), MAX_JSON).reader()).use { r -> r.isLenient = true; block(r) }
        } catch (e: IllegalStateException) { throw SourceException(ErrorKind.BAD_RESPONSE, cause = e)
        } catch (e: android.util.MalformedJsonException) { throw SourceException(ErrorKind.BAD_RESPONSE, cause = e)
        } catch (e: EOFException) { throw SourceException(ErrorKind.BAD_RESPONSE, cause = e) }

        @Suppress("UNCHECKED_CAST") fun readObject(stream: InputStream): Json = parse(stream) { readValue(it) as? Json ?: emptyMap() }

        /** Alle einfachen Werte werden zu String, damit "1", 1 und 1.0 gleich behandelt werden. */
        private fun readValue(r: JsonReader): Any? = when (r.peek()) {
            JsonToken.BEGIN_OBJECT -> { val m = HashMap<String, Any?>(); r.beginObject(); while (r.hasNext()) m[r.nextName()] = readValue(r); r.endObject(); m }
            JsonToken.BEGIN_ARRAY -> { val l = ArrayList<Any?>(); r.beginArray(); while (r.hasNext()) l += readValue(r); r.endArray(); l }
            JsonToken.BOOLEAN -> if (r.nextBoolean()) "1" else "0"
            JsonToken.NULL -> { r.nextNull(); null }
            else -> r.nextString()
        }

        private val BASE64 = Regex("^[A-Za-z0-9+/\\r\\n]+={0,2}$")
        /** Titel kommen ueblicherweise Base64-kodiert, manche Anbieter liefern Klartext. */
        fun decode(text: String?): String? {
            if (text == null) return null
            if (text.length % 4 != 0 || !BASE64.matches(text)) return text
            val decoded = runCatching { String(Base64.decode(text, Base64.DEFAULT), Charsets.UTF_8) }.getOrNull() ?: return text
            return if (decoded.isBlank() || '\uFFFD' in decoded || decoded.any { it < ' ' && it !in "\n\r\t" }) text else decoded.trim()
        }
    }
}
