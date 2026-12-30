package app.favuno.player.data.net

import kotlinx.coroutines.runInterruptible
import kotlinx.coroutines.suspendCancellableCoroutine
import okhttp3.Call
import okhttp3.Callback
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import java.io.BufferedInputStream
import java.io.FilterInputStream
import java.io.IOException
import java.io.InputStream
import java.util.concurrent.TimeUnit
import java.util.zip.GZIPInputStream
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/**
 * Gemeinsamer HTTP-Zugang. Unverschluesselte Verbindungen werden auf Netzwerkebene blockiert, solange die
 * Quelle sie nicht ausdruecklich erlaubt. Das gilt auch fuer Weiterleitungen von https auf http.
 * Es gibt absichtlich keinen Logging-Interceptor und keinen Cache, weil Adressen Zugangsdaten enthalten koennen.
 */
class Http(base: OkHttpClient = OkHttpClient()) {
    private val secure = base.newBuilder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .addNetworkInterceptor { chain ->
            if (!chain.request().isHttps) throw CleartextBlockedException()
            chain.proceed(chain.request())
        }.build()
    private val insecure = base.newBuilder().connectTimeout(15, TimeUnit.SECONDS).readTimeout(30, TimeUnit.SECONDS).build()

    fun client(allowInsecure: Boolean): OkHttpClient = if (allowInsecure) insecure else secure

    suspend fun <T> get(url: HttpUrl, allowInsecure: Boolean, read: (InputStream) -> T): T {
        if (!url.isHttps && !allowInsecure) throw SourceException(ErrorKind.INSECURE)
        val request = Request.Builder().url(url).header("User-Agent", USER_AGENT).build()
        return client(allowInsecure).newCall(request).await().use { response ->
            when {
                response.isSuccessful -> runInterruptible { read(response.body.byteStream()) }
                response.code == 401 || response.code == 403 -> throw SourceException(ErrorKind.CREDENTIALS, response.code.toString())
                else -> throw SourceException(ErrorKind.HTTP, response.code.toString())
            }
        }
    }

    companion object {
        const val USER_AGENT = "FAVUNO-Player"
    }
}

private suspend fun Call.await(): Response = suspendCancellableCoroutine { cont ->
    cont.invokeOnCancellation { cancel() }
    enqueue(object : Callback {
        override fun onFailure(call: Call, e: IOException) { if (cont.isActive) cont.resumeWithException(e) }
        override fun onResponse(call: Call, response: Response) { cont.resume(response) { _, r, _ -> r.close() } }
    })
}

/** Bricht ab, wenn mehr als [limit] Bytes gelesen werden (Schutz vor Dekompressionsbomben). */
class LimitedInputStream(stream: InputStream, private val limit: Long) : FilterInputStream(stream) {
    private var total = 0L
    override fun read(): Int = super.read().also { if (it >= 0) count(1) }
    override fun read(b: ByteArray, off: Int, len: Int): Int = super.read(b, off, len).also { if (it > 0) count(it) }
    private fun count(n: Int) { total += n; if (total > limit) throw SizeLimitException() }
}

/** Erkennt gzip an den ersten Bytes, unabhaengig von Dateiendung und Header. */
fun InputStream.maybeGunzip(): InputStream {
    val buffered = BufferedInputStream(this, 64 * 1024)
    buffered.mark(2)
    val a = buffered.read(); val b = buffered.read()
    buffered.reset()
    return if (a == 0x1f && b == 0x8b) GZIPInputStream(buffered, 64 * 1024) else buffered
}

object Urls {
    /** Ergaenzt ein fehlendes Schema mit https und verwirft alles ausser http(s). */
    fun parse(input: String): HttpUrl? {
        val text = input.trim()
        if (text.isEmpty() || text.any { it.isWhitespace() }) return null
        val url = (if ("://" in text) text else "https://$text").toHttpUrlOrNull() ?: return null
        return url.takeIf { it.host.isNotBlank() && ('.' in it.host || ':' in it.host || it.host == "localhost") }
    }

    /** Server-URL eines Xtream-Zugangs: Port und Anbieterpfad bleiben, bekannte Skriptnamen und Parameter entfallen. */
    fun parseServer(input: String): HttpUrl? {
        val url = parse(input) ?: return null
        val scripts = setOf("player_api.php", "get.php", "xmltv.php", "panel_api.php", "")
        val segments = url.pathSegments.toMutableList()
        while (segments.isNotEmpty() && segments.last() in scripts) segments.removeAt(segments.lastIndex)
        return url.newBuilder().query(null).fragment(null).username("").password("").encodedPath("/").apply { segments.forEach { addPathSegment(it) } }.build()
    }
}
