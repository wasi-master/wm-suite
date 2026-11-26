package com.wasimaster.wmtranslate.engine.http

/**
 * The scheme, host and path of an address, read the way java.net.URI reads them, so the checks
 * built on them ([Http.safeForSecrets], [Http.host]) answer in common code as they did on the
 * JVM. Null from [parseOrNull] where java.net.URI threw URISyntaxException: a space, a stray
 * character, a broken %-escape. [host] is null where URI's was: an authority that is no server
 * (an underscore in the name, a port that is not a number, a name whose last label starts with a
 * digit), so such an address is never taken for a private one. An IPv6 host keeps its brackets.
 * [path] is decoded, as URI.getPath() gives it, and null for an opaque address (`mailto:x`).
 */
internal class Uri private constructor(val scheme: String?, val host: String?, val path: String?) {

    companion object {
        fun parseOrNull(text: String): Uri? = try {
            Reader(text).read()
        } catch (_: BadUri) {
            null
        }
    }

    private class BadUri : Exception()

    /** RFC 2396 with java.net.URI's deviations, the parts of it these three answers need. */
    private class Reader(private val s: String) {
        private val n = s.length
        private var scheme: String? = null
        private var host: String? = null
        private var path: String? = null

        fun read(): Uri {
            var p = scanUntil(0, n, err = "/?#", stop = ":")
            if (p >= 0 && at(p, ':')) {
                if (p == 0 || !isAlpha(s[0])) fail()
                only(1, p, false) { isAlpha(it) || isDigit(it) || it in "+-." }
                scheme = s.substring(0, p)
                p++
                if (at(p, '/')) {
                    p = hierarchical(p)
                } else {
                    // Opaque: no host and no path.
                    val q = scanTo(p, n, "#")
                    if (q <= p) fail()
                    only(p, q, true, ::isUric)
                    p = q
                }
            } else {
                p = hierarchical(0)
            }
            if (at(p, '#')) {
                only(p + 1, n, true, ::isUric)
                p = n
            }
            if (p < n) fail()
            return Uri(scheme, host, path?.let(::decode))
        }

        private fun hierarchical(start: Int): Int {
            var p = start
            if (at(p, '/') && at(p + 1, '/')) {
                p += 2
                val q = scanTo(p, n, "/?#")
                if (q > p) {
                    p = authority(p, q)
                } else if (q >= n) {
                    // "http://" and nothing more; an empty authority before a path is allowed.
                    fail()
                }
            }
            val q = scanTo(p, n, "?#")
            only(p, q, true) { isUnreserved(it) || it in ":@&=+$,;/" }
            path = s.substring(p, q)
            p = q
            if (at(p, '?')) {
                p++
                val r = scanTo(p, n, "#")
                only(p, r, true, ::isUric)
                p = r
            }
            return p
        }

        private fun authority(start: Int, end: Int): Int {
            // URI lets a bare % through here (meant for an IPv6 scope) unless the authority opens with ].
            val percent = s[start] != ']'
            val serverChars = scan(start, end, true) { isUserInfo(it) || isAlphanumeric(it) || it in "-.:@[]" || (percent && it == '%') } == end
            val regChars = scan(start, end, true) { isUnreserved(it) || it in "$,;:@&=+" } == end
            if (regChars && !serverChars) return end
            if (serverChars) {
                val parsed = try {
                    server(start, end) == end
                } catch (_: BadUri) {
                    false
                }
                if (parsed) return end
                host = null
                if (regChars) return end
                fail()
            }
            fail()
        }

        private fun server(start: Int, end: Int): Int {
            var p = start
            val userEnd = scanUntil(p, end, err = "/?#", stop = "@")
            if (userEnd in p until end && s[userEnd] == '@') {
                only(p, userEnd, true, ::isUserInfo)
                p = userEnd + 1
            }
            if (p < end && s[p] == '[') {
                p++
                val q = scanUntil(p, end, err = "/?#", stop = "]")
                if (q <= p || q >= end || s[q] != ']') fail()
                val zone = scanTo(p, q, "%")
                if (zone > p && zone < q) {
                    if (!ipv6(s.substring(p, zone))) fail()
                    if (zone + 1 == q) fail()
                    only(zone + 1, q, false) { isAlphanumeric(it) || it == '_' || it == '.' }
                } else if (!ipv6(s.substring(p, q))) {
                    fail()
                }
                host = s.substring(p - 1, q + 1)
                p = q + 1
            } else {
                val q = ipv4Host(p, end)
                p = if (q > p) q else hostname(p, end)
            }
            if (p < end && s[p] == ':') {
                p++
                val q = scan(p, end, false, ::isDigit)
                if (q > p) {
                    s.substring(p, q).toIntOrNull() ?: fail()
                    p = q
                }
            }
            if (p < end) fail()
            return p
        }

        /** Four numbers of at most 255 and nothing after them but a port; -1 when they are not an address. */
        private fun ipv4Host(start: Int, end: Int): Int {
            val m = scan(start, end, false) { isDigit(it) || it == '.' }
            if (m <= start) return -1
            if (!ipv4(s.substring(start, m))) return -1
            if (m < end && s[m] != ':') return -1
            host = s.substring(start, m)
            return m
        }

        private fun hostname(start: Int, end: Int): Int {
            var p = start
            var last = -1
            while (p < end) {
                var q = scan(p, end, false, ::isAlphanumeric)
                if (q <= p) break
                last = p
                p = q
                q = scan(p, end, false) { isAlphanumeric(it) || it == '-' }
                if (q > p) {
                    if (s[q - 1] == '-') fail()
                    p = q
                }
                if (p < end && s[p] == '.') p++ else break
            }
            if (p < end && s[p] != ':') fail()
            if (last < 0) fail()
            // In a name of more than one label the last must start with a letter: 10.0.0.300 is no name.
            if (last > start && !isAlpha(s[last])) fail()
            host = s.substring(start, p)
            return p
        }

        /** The index of the first char of [stop], or -1 when one of [err] comes first, or [end]. */
        private fun scanUntil(start: Int, end: Int, err: String, stop: String): Int {
            var p = start
            while (p < end) {
                val c = s[p]
                if (c in err) return -1
                if (c in stop) break
                p++
            }
            return p
        }

        /** The index of the first char of [stop], or [end]. */
        private fun scanTo(start: Int, end: Int, stop: String): Int {
            var p = start
            while (p < end && s[p] !in stop) p++
            return p
        }

        /**
         * The end of the run from [start] of chars [allowed] takes. With [escapes], a %-escape and
         * a visible character past ASCII are taken too, and a % that starts no escape fails.
         */
        private inline fun scan(start: Int, end: Int, escapes: Boolean, allowed: (Char) -> Boolean): Int {
            var p = start
            while (p < end) {
                val c = s[p]
                if (allowed(c)) {
                    p++
                    continue
                }
                if (escapes) {
                    if (c == '%') {
                        if (p + 3 <= end && isHex(s[p + 1]) && isHex(s[p + 2])) {
                            p += 3
                            continue
                        }
                        fail()
                    }
                    if (isOther(c)) {
                        p++
                        continue
                    }
                }
                break
            }
            return p
        }

        private inline fun only(start: Int, end: Int, escapes: Boolean, allowed: (Char) -> Boolean) {
            if (scan(start, end, escapes, allowed) < end) fail()
        }

        private fun at(p: Int, c: Char): Boolean = p < n && s[p] == c

        private fun fail(): Nothing = throw BadUri()
    }
}

private fun isAlpha(c: Char): Boolean = c in 'a'..'z' || c in 'A'..'Z'
private fun isDigit(c: Char): Boolean = c in '0'..'9'
private fun isAlphanumeric(c: Char): Boolean = isAlpha(c) || isDigit(c)
private fun isHex(c: Char): Boolean = isDigit(c) || c in 'a'..'f' || c in 'A'..'F'
private fun isUnreserved(c: Char): Boolean = isAlphanumeric(c) || c in "-_.!~*'()"
private fun isUric(c: Char): Boolean = isUnreserved(c) || c in ";/?:@&=+$,[]"
private fun isUserInfo(c: Char): Boolean = isUnreserved(c) || c in ";:&=+$,"

/** A character past ASCII that is neither a control nor a space, which URI takes unescaped. */
private fun isOther(c: Char): Boolean =
    c.code > 128 && !c.isISOControl() &&
        c.category != CharCategory.SPACE_SEPARATOR && c.category != CharCategory.LINE_SEPARATOR && c.category != CharCategory.PARAGRAPH_SEPARATOR

private fun ipv4(text: String): Boolean {
    val parts = text.split('.')
    return parts.size == 4 && parts.all { p -> p.isNotEmpty() && p.all(::isDigit) && (p.toIntOrNull() ?: 256) <= 255 }
}

/** An IPv6 address without its brackets: eight groups, or fewer with one `::`, the last two of which may be an IPv4 address. */
private fun ipv6(text: String): Boolean {
    val gap = text.indexOf("::")
    if (gap >= 0 && text.indexOf("::", gap + 1) >= 0) return false
    fun groups(part: String, v4: Boolean): Int? {
        if (part.isEmpty()) return 0
        val list = part.split(':')
        var count = 0
        for ((i, g) in list.withIndex()) {
            if (v4 && i == list.lastIndex && '.' in g) {
                if (!ipv4(g)) return null
                count += 2
            } else {
                if (g.length !in 1..4 || !g.all(::isHex)) return null
                count++
            }
        }
        return count
    }
    if (gap < 0) return groups(text, true) == 8
    val before = groups(text.substring(0, gap), false) ?: return false
    val after = groups(text.substring(gap + 2), true) ?: return false
    return before + after <= 7
}

/** %-escapes decoded as UTF-8, as URI.getPath() does; a broken sequence becomes U+FFFD. */
private fun decode(text: String): String {
    if ('%' !in text) return text
    val out = StringBuilder(text.length)
    var i = 0
    while (i < text.length) {
        if (text[i] != '%') {
            out.append(text[i++])
            continue
        }
        val bytes = ArrayList<Byte>()
        while (i + 2 < text.length && text[i] == '%') {
            bytes += text.substring(i + 1, i + 3).toInt(16).toByte()
            i += 3
        }
        if (bytes.isEmpty()) out.append(text[i++]) else out.append(bytes.toByteArray().decodeToString())
    }
    return out.toString()
}
