package com.wasimaster.wmtranslate.engine.http

import com.wasimaster.wmtranslate.engine.ai.StreamFailure
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import okio.Buffer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.IOException
import java.net.ServerSocket
import kotlin.concurrent.thread

/** Timeouts and the line ceiling, against a socket that answers as slowly as asked. */
class OkHttpTransportTest {

    private val tag = NetTag("test")

    /** Serves one request: writes the head, then each chunk after its pause. */
    private fun serve(vararg steps: Pair<Long, String>): String {
        val server = ServerSocket(0)
        thread(isDaemon = true) {
            server.use { s ->
                s.accept().use { socket ->
                    val input = socket.getInputStream().bufferedReader()
                    while (input.readLine().orEmpty().isNotEmpty()) Unit
                    val out = socket.getOutputStream()
                    try {
                        out.write("HTTP/1.1 200 OK\r\nContent-Type: text/plain\r\nConnection: close\r\n\r\n".toByteArray())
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

    @Test fun sendGivesUpOnATricklingServerAfterItsTimeout() = runBlocking {
        // Every gap is far under the 60 s read timeout, so before this only the server's
        // patience ended the call.
        val url = serve(*Array(40) { 100L to "x" })
        val started = System.currentTimeMillis()
        try {
            OkHttpTransport().send(HttpRequest("GET", url, tag = tag, timeoutMs = 700))
            fail("a 4 s answer finished inside a 0.7 s timeout")
        } catch (e: IOException) {
            assertTrue("took ${System.currentTimeMillis() - started} ms", System.currentTimeMillis() - started < 3_000)
        }
    }

    @Test fun aStreamThatKeepsTalkingOutlastsItsTimeout() = runBlocking {
        // 1.5 s in all, 0.1 s at a time, against a 0.6 s timeout: a long answer, never quiet.
        val url = serve(*Array(15) { 100L to "line $it\n" })
        val lines = OkHttpTransport().lines(HttpRequest("POST", url, tag = tag, timeoutMs = 600)).toList()
        assertEquals((0 until 15).map { "line $it" }, lines)
    }

    @Test fun aStreamThatGoesQuietFails() = runBlocking {
        val url = serve(0L to "first\n", 3_000L to "late\n")
        val seen = mutableListOf<String>()
        try {
            OkHttpTransport().lines(HttpRequest("POST", url, tag = tag, timeoutMs = 500)).collect { seen += it }
            fail("a 3 s silence passed a 0.5 s idle timeout")
        } catch (e: IOException) {
            assertEquals(listOf("first"), seen)
        }
    }

    @Test fun linesAreReadLikeReadUtf8Line() {
        val source = Buffer().writeUtf8("a\nb\r\n\nlast")
        assertEquals("a", source.readLineCapped(16))
        assertEquals("b", source.readLineCapped(16))
        assertEquals("", source.readLineCapped(16))
        assertEquals("last", source.readLineCapped(16))
        assertNull(source.readLineCapped(16))
    }

    @Test fun aLineAtTheCeilingIsKeptAndOnePastItFails() {
        assertEquals("x".repeat(16), Buffer().writeUtf8("x".repeat(16) + "\n").readLineCapped(16))
        assertEquals("x".repeat(16), Buffer().writeUtf8("x".repeat(16)).readLineCapped(16))
        try {
            Buffer().writeUtf8("x".repeat(17) + "\n").readLineCapped(16)
            fail("a 17-byte line passed a 16-byte ceiling")
        } catch (_: StreamFailure) {
        }
    }

    @Test fun anEndlessLineFromAServerFailsTheStream() = runBlocking {
        val chunk = "y".repeat(1024 * 1024)
        val url = serve(*Array(6) { 0L to chunk })
        try {
            OkHttpTransport().lines(HttpRequest("POST", url, tag = tag, timeoutMs = 5_000)).toList()
            fail("a 6 MB line was read")
        } catch (_: StreamFailure) {
        }
    }
}
