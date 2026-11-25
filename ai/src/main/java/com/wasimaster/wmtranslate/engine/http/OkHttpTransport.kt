package com.wasimaster.wmtranslate.engine.http

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import okhttp3.Call
import okhttp3.Callback
import okhttp3.FormBody
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/**
 * [HttpTransport] over OkHttp. [policy] runs before anything leaves the phone; [observer] sees
 * each call's host, route, status and byte counts.
 */
class OkHttpTransport(
    private val policy: NetPolicy = NetPolicy { _, _ -> },
    private val observer: NetObserver? = null,
    private val userAgent: String = "WMTranslate",
    base: OkHttpClient? = null,
) : HttpTransport {

    private val client: OkHttpClient = (base?.newBuilder() ?: OkHttpClient.Builder())
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .writeTimeout(30, TimeUnit.SECONDS)
        .build()

    private fun build(request: HttpRequest): Pair<Request, Long> {
        val host = Http.host(request.url)
        policy.check(host, request.tag)
        val body: RequestBody? = when (val b = request.body) {
            null -> null
            is HttpBody.Json -> b.text.toRequestBody(JSON)
            is HttpBody.Form -> FormBody.Builder(Charsets.UTF_8).apply { b.fields.forEach { (k, v) -> add(k, v) } }.build()
            is HttpBody.Bytes -> b.bytes.toRequestBody(b.contentType.toMediaType())
        }
        val builder = Request.Builder().url(request.url).header("User-Agent", userAgent)
        request.headers.forEach { (k, v) -> builder.header(k, v) }
        builder.method(request.method, body ?: if (request.method == "POST") ByteArray(0).toRequestBody(null) else null)
        return builder.build() to (body?.contentLength()?.coerceAtLeast(0) ?: 0L)
    }

    private fun clientFor(request: HttpRequest): OkHttpClient =
        if (request.timeoutMs == DEFAULT_TIMEOUT) client
        else client.newBuilder().callTimeout(request.timeoutMs, TimeUnit.MILLISECONDS).build()

    override suspend fun send(request: HttpRequest): HttpResponse = withContext(Dispatchers.IO) {
        val (okRequest, sent) = build(request)
        val call = clientFor(request).newCall(okRequest)
        val started = System.currentTimeMillis()
        val logged = observer?.opened(request.tag, request.method, okRequest.url.host)
        try {
            val response = call.await()
            response.use { r ->
                val text = r.body.string()
                logged?.finished(r.code, sent, text.length.toLong(), System.currentTimeMillis() - started)
                HttpResponse(r.code, r.headers.toMultimap(), text)
            }
        } catch (e: Throwable) {
            logged?.failed(e, System.currentTimeMillis() - started)
            throw e
        }
    }

    override fun lines(request: HttpRequest): Flow<String> = callbackFlow {
        val (okRequest, sent) = build(request)
        val call = clientFor(request).newCall(okRequest)
        val started = System.currentTimeMillis()
        val logged = observer?.opened(request.tag, request.method, okRequest.url.host)
        // Read on its own coroutine, so a collector that goes away cancels the call and the
        // blocked read under it fails at once rather than waiting for the server's next line.
        launch(Dispatchers.IO) {
            var received = 0L
            try {
                call.execute().use { response ->
                    if (!response.isSuccessful) {
                        // Only the start: an error page can be megabytes, and only 500 characters are kept.
                        val snippet = response.peekBody(4096).string().take(500)
                        throw HttpException(response.code, snippet, retryAfter(response))
                    }
                    val source = response.body.source()
                    while (true) {
                        val line = source.readUtf8Line() ?: break
                        received += line.length + 1
                        send(line)
                    }
                    logged?.finished(response.code, sent, received, System.currentTimeMillis() - started)
                }
                channel.close()
            } catch (e: Throwable) {
                logged?.failed(e, System.currentTimeMillis() - started)
                channel.close(e)
            }
        }
        awaitClose { call.cancel() }
    }

    private suspend fun Call.await(): Response = suspendCancellableCoroutine { cont ->
        enqueue(object : Callback {
            override fun onResponse(call: Call, response: Response) = cont.resume(response) { _, _, _ -> response.close() }
            override fun onFailure(call: Call, e: IOException) {
                if (!cont.isCancelled) cont.resumeWithException(e)
            }
        })
        cont.invokeOnCancellation { runCatching { cancel() } }
    }

    companion object {
        private val JSON = "application/json; charset=utf-8".toMediaType()
        private const val DEFAULT_TIMEOUT = 20_000L

        fun retryAfter(response: Response): Long? = Http.retryAfterMs(response.header("Retry-After"))
    }
}

/** Throws [HttpException] for anything outside 2xx, with the service's message. */
fun HttpResponse.orThrow(): HttpResponse {
    if (ok) return this
    throw HttpException(status, body.take(500), Http.retryAfterMs(header("Retry-After")))
}
