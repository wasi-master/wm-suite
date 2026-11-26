package com.wasimaster.wmtranslate.engine.http

import com.wasimaster.wmtranslate.engine.ai.StreamFailure
import io.ktor.utils.io.ByteReadChannel
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.IOException
import java.net.ServerSocket
import kotlin.concurrent.thread

/** The OkHttp transport's timeouts and line ceiling, held by the Ktor one. */
class KtorTransportTest {

    private val tag = NetTag("test")

    /** Serves one request: writes the head, then each chunk after its pause. */
    private fun serve(vararg steps: Pair<Long, String>, head: String = "HTTP/1.1 200 OK"): String {
        val server = ServerSocket(0)
        thread(isDaemon = true) {
            server.use { s ->
                s.accept().use { socket ->
                    val input = socket.getInputStream().bufferedReader()
                    while (input.readLine().orEmpty().isNotEmpty()) Unit
                    val out = socket.getOutputStream()
                    try {
                        out.write("$head\r\nContent-Type: text/plain\r\nRetry-After: 7\r\nConnection: close\r\n\r\n".toByteArray())
                        out.flush()
                        for ((pause, chunk) in steps) {
                            Thread.sleep(pause)
                            out.write(chunk.toByteArray())
                            out.flush()
                        }
                    } catch (_: IOException) {
                        // The client gave up first, which is what some tests want.
                    }
                }
            }
        }
        return "http://127.0.0.1:${server.localPort}/"
    }

    @Test fun sendReadsTheWholeAnswer() = runBlocking {
        val url = serve(0L to "hello ", 50L to "there")
        val r = KtorTransport().use { it.send(HttpRequest("GET", url, tag = tag)) }
        assertEquals(200, r.status)
        assertEquals("hello there", r.body)
        assertEquals("7", r.header("retry-after"))
    }

    @Test fun sendGivesUpOnATricklingServerAfterItsTimeout() = runBlocking {
        val url = serve(*Array(40) { 100L to "x" })
        val started = System.currentTimeMillis()
        try {
            KtorTransport().use { it.send(HttpRequest("GET", url, tag = tag, timeoutMs = 700)) }
            fail("a 4 s answer finished inside a 0.7 s timeout")
        } catch (e: IOException) {
            assertTrue("took ${System.currentTimeMillis() - started} ms", System.currentTimeMillis() - started < 3_000)
        }
    }

    @Test fun aStreamThatKeepsTalkingOutlastsItsTimeout() = runBlocking {
        val url = serve(*Array(15) { 100L to "line $it\n" })
        val lines = KtorTransport().use { it.lines(HttpRequest("POST", url, tag = tag, timeoutMs = 600)).toList() }
        assertEquals((0 until 15).map { "line $it" }, lines)
    }

    @Test fun aStreamThatGoesQuietFails() = runBlocking {
        val url = serve(0L to "first\n", 3_000L to "late\n")
        val seen = mutableListOf<String>()
        try {
            KtorTransport().use { t -> t.lines(HttpRequest("POST", url, tag = tag, timeoutMs = 500)).collect { seen += it } }
            fail("a 3 s silence passed a 0.5 s idle timeout")
        } catch (e: IOException) {
            assertEquals(listOf("first"), seen)
        }
    }

    @Test fun aStreamRefusedGivesItsStatusAndMessage() = runBlocking {
        val url = serve(0L to "slow down", head = "HTTP/1.1 429 Too Many Requests")
        try {
            KtorTransport().use { it.lines(HttpRequest("POST", url, tag = tag)).toList() }
            fail("a 429 streamed")
        } catch (e: HttpException) {
            assertEquals(429, e.status)
            assertEquals("slow down", e.snippet)
            assertEquals(7_000L, e.retryAfterMs)
        }
    }

    @Test fun anEndlessLineFromAServerFailsTheStream() = runBlocking {
        val chunk = "y".repeat(1024 * 1024)
        val url = serve(*Array(6) { 0L to chunk })
        try {
            KtorTransport().use { it.lines(HttpRequest("POST", url, tag = tag, timeoutMs = 5_000)).toList() }
            fail("a 6 MB line was read")
        } catch (_: StreamFailure) {
        }
    }

    @Test fun thePolicyRunsBeforeAnythingIsSent() = runBlocking {
        val transport = KtorTransport(policy = { _, _ -> throw NetworkBlocked("offline") })
        try {
            transport.send(HttpRequest("GET", "http://127.0.0.1:9/", tag = tag))
            fail("the offline lock let a call through")
        } catch (_: NetworkBlocked) {
        }
        transport.close()
    }

    private fun reader(text: String, limit: Long) = LineReader(ByteReadChannel(text.toByteArray()), limit)

    @Test fun linesAreReadLikeReadUtf8Line() = runBlocking {
        val r = reader("a\nb\r\n\nlast", 16)
        assertEquals("a", r.readLine())
        assertEquals("b", r.readLine())
        assertEquals("", r.readLine())
        assertEquals("last", r.readLine())
        assertNull(r.readLine())
        assertNull(r.readLine())
    }

    @Test fun aLineAtTheCeilingIsKeptAndOnePastItFails() = runBlocking {
        assertEquals("x".repeat(16), reader("x".repeat(16) + "\n", 16).readLine())
        assertEquals("x".repeat(16), reader("x".repeat(16), 16).readLine())
        try {
            reader("x".repeat(17) + "\n", 16).readLine()
            fail("a 17-byte line passed a 16-byte ceiling")
        } catch (_: StreamFailure) {
        }
    }

    @Test fun longLinesAcrossTheBufferComeWhole() = runBlocking {
        val lines = List(50) { i -> "é".repeat(i * 997) }
        val r = reader(lines.joinToString("\n"), 1_000_000)
        assertEquals(lines, List(50) { r.readLine() })
        assertNull(r.readLine())
    }
}
