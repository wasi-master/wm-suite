package com.wasimaster.wmtranslate.engine.http

import com.wasimaster.wmtranslate.engine.ai.StreamFailure
import io.ktor.client.HttpClient
import io.ktor.client.HttpClientConfig
import io.ktor.client.network.sockets.SocketTimeoutException
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.plugins.HttpTimeoutConfig
import io.ktor.client.plugins.timeout
import io.ktor.client.request.HttpRequestBuilder
import io.ktor.client.request.prepareRequest
import io.ktor.client.request.request
import io.ktor.client.request.setBody
import io.ktor.client.request.url
import io.ktor.client.statement.bodyAsChannel
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpMethod
import io.ktor.http.content.ByteArrayContent
import io.ktor.http.isSuccess
import io.ktor.utils.io.ByteReadChannel
import io.ktor.utils.io.readAvailable
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.time.TimeSource
import io.ktor.client.statement.HttpResponse as KtorResponse

/**
 * [HttpTransport] over Ktor, for the desktop, the browser and the terminal, with the limits
 * [OkHttpTransport] keeps on the phone: 15 s to connect, 60 s between the bytes of an answer,
 * and [HttpRequest.timeoutMs] as a cap on the whole of a [send] when the caller chose one (the
 * default leaves it uncapped). [policy] runs before anything leaves the machine; [observer] sees
 * each call's host, route, status and byte counts.
 *
 * A browser's fetch has no timeouts of its own, and Ktor gives it no gap between bytes, so the
 * waits a caller sets are kept here rather than by the engine: the cap on a [send], and in
 * [lines] how long the stream may go quiet. The 60 s between bytes of a [send] with no cap of its
 * own is the engine's, and so holds wherever the engine has one (not in a browser). Ktor has one
 * socket timeout for reading and writing, so a request body may take 60 s to write rather than
 * OkHttp's 30.
 *
 * [base] is a client to share an engine with; the transport makes its own from it, which
 * [close] closes, and leaves [base] as it was.
 */
class KtorTransport(
    private val policy: NetPolicy = NetPolicy { _, _ -> },
    private val observer: NetObserver? = null,
    /** Null sends none: in a browser the header is the browser's, and setting it costs a CORS preflight. */
    private val userAgent: String? = "WMTranslate",
    base: HttpClient? = null,
) : HttpTransport, AutoCloseable {

    private val client: HttpClient = base?.config { limits() } ?: HttpClient { limits() }

    private fun HttpClientConfig<*>.limits() {
        expectSuccess = false
        install(HttpTimeout) {
            connectTimeoutMillis = CONNECT_TIMEOUT
            socketTimeoutMillis = READ_TIMEOUT
            requestTimeoutMillis = HttpTimeoutConfig.INFINITE_TIMEOUT_MS
        }
    }

    /** The body as it goes on the wire; checked before anything is sent, as OkHttp builds its request first. */
    private fun content(request: HttpRequest): ByteArrayContent? = when (val b = request.body) {
        // A POST always carries a body, if an empty one, as OkHttp insists.
        null -> if (request.method == "POST") ByteArrayContent(ByteArray(0)) else null
        is HttpBody.Json -> ByteArrayContent(b.text.encodeToByteArray(), JSON)
        is HttpBody.Form -> ByteArrayContent(
            b.fields.joinToString("&") { (k, v) -> Http.encode(k) + "=" + Http.encode(v) }.encodeToByteArray(),
            ContentType.Application.FormUrlEncoded,
        )
        is HttpBody.Bytes -> ByteArrayContent(b.bytes, ContentType.parse(b.contentType))
    }

    private fun HttpRequestBuilder.configure(request: HttpRequest, content: ByteArrayContent?) {
        method = HttpMethod(request.method)
        url(request.url)
        userAgent?.let { headers.set(HttpHeaders.UserAgent, it) }
        // A Content-Type here stands only when the body has none, as with OkHttp. The two headers
        // the engine alone may set are left to it.
        request.headers.forEach { (k, v) -> if (!HttpHeaders.isUnsafe(k)) headers.set(k, v) }
        if (content != null) setBody(content)
    }

    override suspend fun send(request: HttpRequest): HttpResponse {
        val host = Http.host(request.url)
        policy.check(host, request.tag)
        val content = content(request)
        val sent = content?.contentLength ?: 0L
        val started = TimeSource.Monotonic.markNow()
        val logged = observer?.opened(request.tag, request.method, host)
        try {
            // See OkHttpTransport.clientFor: a timeout the caller chose caps the whole call; the
            // default caps nothing, and a stalled server is caught between bytes.
            val cap = request.timeoutMs.takeIf { it != DEFAULT_TIMEOUT && it > 0 }
            val exchange: suspend () -> HttpResponse = {
                val r = client.request { configure(request, content) }
                val text = r.bodyAsText()
                HttpResponse(r.status.value, headersOf(r), text)
            }
            val response = if (cap == null) exchange() else withTimeoutOrNull(cap) { exchange() } ?: throw SocketTimeoutException("No whole answer within $cap ms")
            logged?.finished(response.status, sent, response.body.length.toLong(), started.elapsedNow().inWholeMilliseconds)
            return response
        } catch (e: Throwable) {
            logged?.failed(e, started.elapsedNow().inWholeMilliseconds)
            throw e
        }
    }

    /**
     * As in [OkHttpTransport], [HttpRequest.timeoutMs] is how long the stream may go quiet: the
     * wait for the answer to start (a local model loading) and the gap between any two lines. A
     * long answer that keeps arriving is never cut off. A collector that goes away cancels the call.
     */
    override fun lines(request: HttpRequest): Flow<String> = channelFlow {
        val host = Http.host(request.url)
        policy.check(host, request.tag)
        val content = content(request)
        val sent = content?.contentLength ?: 0L
        val started = TimeSource.Monotonic.markNow()
        val logged = observer?.opened(request.tag, request.method, host)
        val quiet = request.timeoutMs.coerceAtLeast(0)
        var received = 0L
        try {
            coroutineScope {
                val answered = CompletableDeferred<Unit>()
                val reading = async {
                    client.prepareRequest {
                        configure(request, content)
                        // The quiet time is kept below, the same on every engine, not by the socket.
                        timeout { socketTimeoutMillis = HttpTimeoutConfig.INFINITE_TIMEOUT_MS }
                    }.execute { response ->
                        answered.complete(Unit)
                        val body = response.bodyAsChannel()
                        if (!response.status.isSuccess()) {
                            // Only the start: an error page can be megabytes, and only 500 characters are kept.
                            val snippet = quietly(quiet) { readUpTo(body, 4096) }.decodeToString().take(500)
                            throw HttpException(response.status.value, snippet, Http.retryAfterMs(response.headers["Retry-After"]))
                        }
                        val reader = LineReader(body, MAX_LINE_BYTES)
                        while (true) {
                            val line = quietly(quiet) { reader.readLine() } ?: break
                            received += line.length + 1
                            send(line)
                        }
                        logged?.finished(response.status.value, sent, received, started.elapsedNow().inWholeMilliseconds)
                    }
                }
                if (quiet > 0 && withTimeoutOrNull(quiet) { answered.await() } == null) throw quietTimeout(quiet)
                reading.await()
            }
        } catch (e: Throwable) {
            logged?.failed(e, started.elapsedNow().inWholeMilliseconds)
            throw e
        }
    }

    override fun close() {
        client.close()
    }

    private fun headersOf(r: KtorResponse): Map<String, List<String>> =
        // Names in lower case, as OkHttp's toMultimap gives them.
        r.headers.entries().associate { (k, v) -> k.lowercase() to v }

    private class Box<T>(val value: T)

    /** [block], failing with a SocketTimeoutException (an IOException) once it has waited [ms]; no limit for 0. */
    private suspend fun <T> quietly(ms: Long, block: suspend () -> T): T {
        if (ms <= 0) return block()
        val box = withTimeoutOrNull(ms) { Box(block()) } ?: throw quietTimeout(ms)
        return box.value
    }

    private fun quietTimeout(ms: Long) = SocketTimeoutException("Nothing came for $ms ms")

    private suspend fun readUpTo(channel: ByteReadChannel, max: Int): ByteArray {
        val buffer = ByteArray(max)
        var n = 0
        while (n < max) {
            val r = channel.readAvailable(buffer, n, max - n)
            if (r < 0) break
            n += r
        }
        return buffer.copyOf(n)
    }

    companion object {
        private val JSON = ContentType.parse("application/json; charset=utf-8")
        private const val DEFAULT_TIMEOUT = 20_000L
        private const val CONNECT_TIMEOUT = 15_000L
        private const val READ_TIMEOUT = 60_000L

        /** The longest line [lines] will hold, as in [OkHttpTransport]. */
        internal const val MAX_LINE_BYTES = 4L * 1024 * 1024
    }
}

/**
 * Lines of a byte stream as OkHttp's capped readUtf8Line reads them: a line without its `\n` or
 * `\r\n`, or null at the end, the last line kept though no newline ends it. A line longer than
 * [limit] bytes fails with [StreamFailure] rather than being read.
 */
internal class LineReader(private val channel: ByteReadChannel, private val limit: Long) {
    private var buffer = ByteArray(8192)
    private var start = 0
    private var end = 0

    /** How far from [start] there is surely no newline. */
    private var scanned = 0
    private var exhausted = false

    suspend fun readLine(): String? {
        while (true) {
            val window = minOf(end.toLong(), start + limit + 1).toInt()
            var i = maxOf(scanned, start)
            while (i < window) {
                if (buffer[i] == NEWLINE) {
                    val line = buffer.decodeToString(start, i)
                    start = i + 1
                    scanned = start
                    return line.removeSuffix("\r")
                }
                i++
            }
            scanned = window
            if (end - start > limit) throw StreamFailure("The service sent a line longer than ${limit / (1024 * 1024)} MB")
            if (exhausted || !fill()) {
                if (start == end) return null
                val line = buffer.decodeToString(start, end)
                start = end
                scanned = end
                return line.removeSuffix("\r")
            }
        }
    }

    /** More bytes from the channel; false at its end. */
    private suspend fun fill(): Boolean {
        if (end == buffer.size) {
            if (start > 0) {
                buffer.copyInto(buffer, 0, start, end)
                end -= start
                scanned -= start
                start = 0
            } else {
                buffer = buffer.copyOf(buffer.size * 2)
            }
        }
        val n = channel.readAvailable(buffer, end, buffer.size - end)
        if (n < 0) {
            exhausted = true
            return false
        }
        end += n
        return true
    }

    private companion object {
        const val NEWLINE = '\n'.code.toByte()
    }
}
