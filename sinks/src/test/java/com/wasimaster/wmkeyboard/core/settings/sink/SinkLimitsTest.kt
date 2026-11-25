package com.wasimaster.wmkeyboard.core.settings.sink

import com.wasimaster.wmkeyboard.core.settings.sink.imap.ImapClient
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.StringReader

/** Servers that never stop talking, or hand the same page back, end in an error or the pages read. */
class SinkLimitsTest {

    /** Endless bytes: what a server that never closes the data connection sends. */
    private class Endless(private val byte: Int = 'x'.code) : InputStream() {
        override fun read(): Int = byte
        override fun read(b: ByteArray, off: Int, len: Int): Int {
            b.fill(byte.toByte(), off, off + len)
            return len
        }
    }

    @Test fun aStreamPastItsCapFails() {
        val e = runCatching { Endless().readCapped(1024 * 1024, "test") }.exceptionOrNull()
        assertTrue(e is IOException)
        assertArrayEquals(ByteArray(10) { 1 }, ByteArrayInputStream(ByteArray(10) { 1 }).readCapped(10, "test"))
    }

    @Test fun aLinePastItsCapFails() {
        assertEquals("250 ok", StringReader("250 ok\r\nnext").readLineCapped(100, "test"))
        assertNull(StringReader("").readLineCapped(100, "test"))
        val e = runCatching { StringReader("x".repeat(101)).readLineCapped(100, "test") }.exceptionOrNull()
        assertTrue(e is IOException)
    }

    @Test fun aRepeatedTokenEndsTheListing() {
        val tokens = PageTokens()
        assertEquals("a", tokens.next("a"))
        assertEquals("b", tokens.next("b"))
        assertNull(tokens.next("a"))
        assertNull(tokens.next(""))
        assertNull(tokens.next(null))
    }

    /** One line with literal after literal, each under the per-literal cap: the whole was never capped. */
    @Test fun anImapReplyOfEndlessLiteralsFails() {
        val chunk = 8 * 1024 * 1024
        val server = object : InputStream() {
            private var pending = ByteArrayInputStream("* 1 FETCH {$chunk}\r\n".toByteArray())
            private var body = 0
            override fun read(): Int {
                val b = pending.read()
                if (b >= 0) return b
                if (body < chunk) { body++; return 'x'.code }
                body = 0
                pending = ByteArrayInputStream(" {$chunk}\r\n".toByteArray())
                return pending.read()
            }
            override fun read(b: ByteArray, off: Int, len: Int): Int {
                if (pending.available() == 0 && body < chunk) {
                    val n = minOf(len, chunk - body)
                    b.fill('x'.code.toByte(), off, off + n)
                    body += n
                    return n
                }
                b[off] = read().toByte()
                return 1
            }
        }
        val client = ImapClient(server, ByteArrayOutputStream())
        val e = runCatching { client.readReply() }.exceptionOrNull()
        assertTrue("$e", e is IOException)
    }
}
