package com.wasimaster.wmkeyboard.core.settings.sink

import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.Reader

/**
 * How much any one server answer may hold. Each is far above anything a real
 * server sends a backup app, and far below what fills a phone's memory: a broken
 * or hostile server that keeps talking gets an IOException, not an app that runs
 * out of memory or loops forever.
 */
internal object SinkLimits {
    /** One backup file read back whole. */
    const val FILE_BYTES = 128L * 1024 * 1024

    /** A directory listing, a protocol reply, everything that is not a file. */
    const val LISTING_BYTES = 16L * 1024 * 1024

    /** Pages of one listing; at a hundred names a page, more than any backup folder holds. */
    const val PAGES = 10_000
}

/** All of this stream, or an IOException once it passes [limit] bytes. */
internal fun InputStream.readCapped(limit: Long, what: String): ByteArray {
    val out = ByteArrayOutputStream()
    val buffer = ByteArray(64 * 1024)
    while (true) {
        val n = read(buffer)
        if (n < 0) return out.toByteArray()
        if (out.size() + n.toLong() > limit) throw IOException("$what is over ${limit / (1024 * 1024)} MB")
        out.write(buffer, 0, n)
    }
}

/** One line without its `\n` or `\r\n`, null at the end, or an IOException past [limit] characters. */
internal fun Reader.readLineCapped(limit: Int, what: String): String? {
    val out = StringBuilder()
    while (true) {
        val c = read()
        if (c < 0) return if (out.isEmpty()) null else out.toString()
        if (c == '\n'.code) return out.removeSuffix("\r").toString()
        if (out.length >= limit) throw IOException("$what: line over $limit characters")
        out.append(c.toChar())
    }
}

/**
 * The continuation tokens (S3's, Dropbox's cursors, Drive's page tokens) one listing has been
 * handed. A server that hands one back a second time would have the listing ask for the same
 * page forever; [next] ends it there instead, with the pages already read.
 */
internal class PageTokens {
    private val seen = HashSet<String>()

    /** [token] when it is one to go on with: not empty, not seen before, and the pages not run out. */
    fun next(token: String?): String? =
        token?.takeIf { it.isNotEmpty() && seen.size < SinkLimits.PAGES && seen.add(it) }
}
