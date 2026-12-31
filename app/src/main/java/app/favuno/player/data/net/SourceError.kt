package app.favuno.player.data.net

import java.io.FileNotFoundException
import java.io.IOException
import java.io.InterruptedIOException
import java.net.ConnectException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.security.cert.CertificateException
import javax.net.ssl.SSLException

/** Unterscheidbare Ursachen fuer eine gescheiterte Quelle. Texte liegen in den String-Ressourcen. */
enum class ErrorKind {
    INVALID_URL, OFFLINE, DNS, TIMEOUT, CONNECT, TLS, INSECURE, CREDENTIALS, EXPIRED, BLOCKED, HTTP, EMPTY, BAD_FILE, FILE_ACCESS,
    STREAM_NOT_LIST, BAD_RESPONSE, TOO_LARGE, SECRET_MISSING, UNKNOWN,
}

/** Die Meldung enthaelt bewusst weder Adresse noch Zugangsdaten. */
class SourceException(val kind: ErrorKind, val detail: String? = null, cause: Throwable? = null) :
    IOException(kind.name + (detail?.let { " ($it)" } ?: ""), cause)

class CleartextBlockedException : IOException("INSECURE")
class SizeLimitException : IOException("TOO_LARGE")

fun Throwable.toSourceException(): SourceException {
    // Bei mehreren Serveradressen haengt OkHttp weitere Ursachen als „suppressed" an.
    val chain = generateSequence(this) { it.cause }.take(8).flatMap { sequenceOf(it) + it.suppressed.asSequence().flatMap { s -> generateSequence(s) { c -> c.cause }.take(4) } }.toList()
    chain.filterIsInstance<SourceException>().firstOrNull()?.let { return it }
    val kind = when {
        chain.any { it is CleartextBlockedException } -> ErrorKind.INSECURE
        chain.any { it is SizeLimitException } -> ErrorKind.TOO_LARGE
        chain.any { it is UnknownHostException } -> ErrorKind.DNS
        chain.any { it is SocketTimeoutException } -> ErrorKind.TIMEOUT
        chain.any { it is SSLException || it is CertificateException } -> ErrorKind.TLS
        chain.any { it is ConnectException } -> ErrorKind.CONNECT
        chain.any { it is SecurityException || it is FileNotFoundException } -> ErrorKind.FILE_ACCESS
        chain.any { it is InterruptedIOException } -> ErrorKind.TIMEOUT
        chain.any { it is IOException } -> ErrorKind.CONNECT
        else -> ErrorKind.UNKNOWN
    }
    return SourceException(kind, cause = this)
}
