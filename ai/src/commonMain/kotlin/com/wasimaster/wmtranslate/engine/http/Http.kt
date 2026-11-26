package com.wasimaster.wmtranslate.engine.http

import kotlinx.coroutines.flow.Flow
import kotlinx.io.IOException

/** What a request is for, for the network log and the offline lock. Never carries the text. */
data class NetTag(
    /** The feature that asked: `text`, `camera`, `document`, `models`… */
    val feature: String,
    /** The provider row that asked, or null for the app's own fetches. */
    val provider: String? = null,
    /** The call site's route, without a query: `/translate_a/single`. */
    val route: String? = null,
)

class HttpRequest(
    val method: String,
    val url: String,
    val headers: Map<String, String> = emptyMap(),
    val body: HttpBody? = null,
    val tag: NetTag,
    val timeoutMs: Long = 20_000,
)

sealed interface HttpBody {
    class Json(val text: String) : HttpBody
    class Form(val fields: List<Pair<String, String>>) : HttpBody
    class Bytes(val bytes: ByteArray, val contentType: String) : HttpBody
}

class HttpResponse(val status: Int, val headers: Map<String, List<String>>, val body: String) {
    val ok: Boolean get() = status in 200..299
    fun header(name: String): String? = headers.entries.firstOrNull { it.key.equals(name, ignoreCase = true) }?.value?.firstOrNull()
}

/**
 * A request that got an answer the caller did not want. [snippet] is the first part of the
 * service's own message, which is usually what explains it.
 */
class HttpException(val status: Int, val snippet: String?, val retryAfterMs: Long? = null) :
    IOException("HTTP $status" + (snippet?.let { ": ${it.take(200)}" } ?: ""))

/** Refused before it left the phone: the offline lock, or a build without the internet. */
class NetworkBlocked(message: String) : IOException(message)

/**
 * The one way the engine reaches a network. Providers never see OkHttp or Ktor; the app hands
 * them a transport that logs every call and honours the offline lock ([OkHttpTransport] on the
 * phone, [KtorTransport] everywhere), and tests hand them a fake.
 */
interface HttpTransport {
    /** Sends and reads the whole answer. Cancelling the coroutine cancels the call. */
    suspend fun send(request: HttpRequest): HttpResponse

    /** The answer line by line as it arrives: server-sent events and NDJSON. */
    fun lines(request: HttpRequest): Flow<String>
}

/** Sees every call, for the network log. Gets the host and route, never the body. */
interface NetObserver {
    fun opened(tag: NetTag, method: String, host: String): NetCall
}

interface NetCall {
    fun finished(status: Int, sent: Long, received: Long, millis: Long)
    fun failed(error: Throwable, millis: Long)
}

/** Decides whether a call may leave the phone at all. Throws [NetworkBlocked] when not. */
fun interface NetPolicy {
    fun check(host: String, tag: NetTag)
}

object Http {
    /**
     * [value] as URLEncoder.encode wrote it in UTF-8 (form encoding): letters, digits and `.-*_`
     * as they are, a space as `+`, every other byte as `%XX` in upper case.
     */
    fun encode(value: String): String {
        val bytes = value.encodeToByteArray()
        val out = StringBuilder(bytes.size)
        for (b in bytes) {
            val c = b.toInt() and 0xFF
            val ch = c.toChar()
            when {
                ch in 'a'..'z' || ch in 'A'..'Z' || ch in '0'..'9' || ch == '.' || ch == '-' || ch == '*' || ch == '_' -> out.append(ch)
                ch == ' ' -> out.append('+')
                else -> out.append('%').append(HEX[c shr 4]).append(HEX[c and 0xF])
            }
        }
        return out.toString()
    }

    private const val HEX = "0123456789ABCDEF"

    /**
     * A server address as people type it: a bare host gets `https://`, a trailing slash goes.
     * Only http and https are accepted.
     */
    fun base(raw: String): String {
        val trimmed = raw.trim()
        require(trimmed.isNotEmpty()) { "No address" }
        val withScheme = when {
            trimmed.startsWith("http://", ignoreCase = true) || trimmed.startsWith("https://", ignoreCase = true) -> trimmed
            "://" in trimmed -> throw IllegalArgumentException("Only http and https addresses work")
            else -> "https://$trimmed"
        }
        return withScheme.trimEnd('/')
    }

    /**
     * Whether a key may go to [url]: always over https; over http only to this phone or a
     * private network address, where a person runs their own server.
     */
    fun safeForSecrets(url: String): Boolean {
        val uri = Uri.parseOrNull(url) ?: return false
        if (uri.scheme.equals("https", ignoreCase = true)) return true
        // Plain http to a private address, then; never ftp or anything else.
        if (!uri.scheme.equals("http", ignoreCase = true)) return false
        val host = uri.host ?: return false
        if (host == "localhost" || host.endsWith(".local") || host.endsWith(".lan") || host.endsWith(".home.arpa")) return true
        // Every label a number: with the others dropped, "10.1.2.3.example.com" passed as 10.1.2.3.
        val labels = host.split('.')
        val parts = labels.mapNotNull { it.toIntOrNull()?.takeIf { n -> n in 0..255 } }
        if (labels.size == 4 && parts.size == 4) {
            val (a, b) = parts[0] to parts[1]
            return a == 10 || a == 127 || (a == 192 && b == 168) || (a == 172 && b in 16..31) || (a == 100 && b in 64..127)
        }
        val v6 = host.lowercase()
        return v6.startsWith("[fd") || v6.startsWith("[fe80") || v6 == "[::1]"
    }

    /** Retry-After in seconds as millis; null for a date, a negative or a value past what millis hold. */
    fun retryAfterMs(header: String?): Long? =
        header?.trim()?.toLongOrNull()?.takeIf { it in 0..Long.MAX_VALUE / 1000 }?.times(1000)

    /** The host of [url], for the log and the policy. */
    fun host(url: String): String = Uri.parseOrNull(url)?.host.orEmpty()
}

/** Throws [HttpException] for anything outside 2xx, with the service's message. */
fun HttpResponse.orThrow(): HttpResponse {
    if (ok) return this
    throw HttpException(status, body.take(500), Http.retryAfterMs(header("Retry-After")))
}
