package com.wasimaster.wmtranslate.engine.http

import org.junit.Assert.assertEquals
import org.junit.Test
import java.net.URI
import java.net.URLEncoder
import java.util.Random

/** The common URI reader against java.net.URI, which the checks were first written over. */
class UriTest {

    private fun javaUri(text: String): Triple<String?, String?, String?>? =
        runCatching { URI(text) }.getOrNull()?.let { Triple(it.scheme, it.host, it.path) }

    private fun ours(text: String): Triple<String?, String?, String?>? =
        Uri.parseOrNull(text)?.let { Triple(it.scheme, it.host, it.path) }

    private val samples = listOf(
        "https://api.example.com", "https://api.example.com/v1/messages", "http://localhost:11434/api/chat", "http://192.168.1.10:1234",
        "http://10.0.0.2", "http://[::1]:11434", "http://[FD12::1]:80/x", "http://[fe80::1%25eth0]/", "http://[fe80::1%eth0]/", "http://[::ffff:10.0.0.1]/",
        "http://[1:2:3:4:5:6:7:8]/", "http://[1:2:3:4:5:6:7::8]/", "http://[1::2::3]/", "http://[zz::1]/", "http://[::1", "http://box.local",
        "http://10.1.2.3.example.com", "http://10.0.0.300", "http://10.0.0", "http://8.8.8.8:", "http://8.8.8.8:x", "http://8.8.8.8:99999999999",
        "http://user:pw@10.0.0.1:80/p", "http://a@b@c/", "http://my_server.local/", "http://-bad.com/", "http://bad-.com/", "http://ok-host.com.",
        "http://1host.com", "http://host.1com", "http://", "http:///path", "http:", "https:x", "mailto:someone@example.com", "example.com:8080/x",
        "/just/a/path", "", "not a url", "http://example.com/a b", "http://example.com/%41%42", "http://example.com/%zz", "http://example.com/%",
        "http://example.com/café", "http://exämple.com/", "http://example.com/?q=a b", "http://example.com/?q=[x]#frag", "http://example.com/#a#b",
        "http://example.com/\u00A0", "http://example.com/%C3%A9%E2", "HTTP://EXAMPLE.COM", "h+t.t-p://x/", "1http://x/", "http://x/[y]",
        "https://generativelanguage.googleapis.com/v1beta/models/gemini-2.5-flash:streamGenerateContent?alt=sse",
        "http://[::1]:11434:80", "http://%41/", "http://ex%41mple.com/", "http://]/", "http://a]b/", "http://[::1]x/",
    )

    @Test fun readsAsJavaNetUriDoes() {
        for (s in samples) assertEquals(s, javaUri(s), ours(s))
    }

    @Test fun randomAddressesReadAsJavaNetUriDoes() {
        val r = Random(2396)
        val alphabet = "aZ09-._~:/?#[]@!$&'()*+,;=% \u00e9\u00A0\u0007".toList()
        val seeds = listOf("http://", "https://", "http://[", "http://10.", "mailto:", "", "//")
        repeat(50_000) {
            val text = seeds[r.nextInt(seeds.size)] + String(CharArray(r.nextInt(16)) { alphabet[r.nextInt(alphabet.size)] })
            assertEquals(text, javaUri(text), ours(text))
        }
    }

    /** Http.safeForSecrets as it was, over java.net.URI. */
    private fun safeBefore(url: String): Boolean {
        val uri = runCatching { URI(url) }.getOrNull() ?: return false
        if (uri.scheme.equals("https", ignoreCase = true)) return true
        if (!uri.scheme.equals("http", ignoreCase = true)) return false
        val host = uri.host ?: return false
        if (host == "localhost" || host.endsWith(".local") || host.endsWith(".lan") || host.endsWith(".home.arpa")) return true
        val labels = host.split('.')
        val parts = labels.mapNotNull { it.toIntOrNull()?.takeIf { n -> n in 0..255 } }
        if (labels.size == 4 && parts.size == 4) {
            val (a, b) = parts[0] to parts[1]
            return a == 10 || a == 127 || (a == 192 && b == 168) || (a == 172 && b in 16..31) || (a == 100 && b in 64..127)
        }
        val v6 = host.lowercase()
        return v6.startsWith("[fd") || v6.startsWith("[fe80") || v6 == "[::1]"
    }

    @Test fun keysOnlyGoWhereTheyDidBefore() {
        for (s in samples) {
            assertEquals(s, safeBefore(s), Http.safeForSecrets(s))
            assertEquals(s, runCatching { URI(s).host }.getOrNull().orEmpty(), Http.host(s))
        }
    }

    @Test fun encodeIsUrlEncoder() {
        for (s in listOf("", "a b", "a+b&c=d", "café ☕", "~*._-", "100%", "\uD83C\uDF89", "line\nbreak")) {
            assertEquals(s, URLEncoder.encode(s, "UTF-8"), Http.encode(s))
        }
    }
}
