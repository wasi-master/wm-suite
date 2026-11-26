package com.wasimaster.wmtranslate.engine.http

import com.wasimaster.wmtranslate.engine.ai.AiConfig
import com.wasimaster.wmtranslate.engine.ai.AnthropicDialect
import com.wasimaster.wmtranslate.engine.ai.ChatEvent
import com.wasimaster.wmtranslate.engine.ai.GeminiDialect
import com.wasimaster.wmtranslate.engine.ai.OllamaDialect
import com.wasimaster.wmtranslate.engine.ai.OpenAiDialect
import com.wasimaster.wmtranslate.engine.ai.StreamFailure
import com.wasimaster.wmtranslate.engine.ai.parseModelList
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Random

/** Where keys may go, Retry-After, and the stream parsers fed junk. */
class HttpTest {

    /** Found by fuzzing: labels that were not numbers were dropped, so a public name with four numbers in it passed as a private address. */
    @Test fun keysGoOverPlainHttpOnlyToPrivateAddresses() {
        for (url in listOf("https://api.example.com", "http://localhost:11434", "http://192.168.1.10:1234", "http://10.0.0.2", "http://172.16.5.5",
            "http://127.0.0.1:8080", "http://[::1]:11434", "http://[FD12::1]:80", "http://box.local", "http://100.64.1.1")) {
            assertTrue(url, Http.safeForSecrets(url))
        }
        for (url in listOf("http://10.1.2.3.example.com", "http://192.168.1.10.evil.net", "http://example.com", "http://8.8.8.8", "http://10.0.0.300",
            "http://172.32.0.1", "ftp://10.0.0.1", "not a url", "http://localhost.example.com")) {
            assertFalse(url, Http.safeForSecrets(url))
        }
    }

    @Test fun retryAfterIsSecondsOrNothing() {
        assertEquals(30_000L, Http.retryAfterMs("30"))
        assertEquals(0L, Http.retryAfterMs(" 0 "))
        assertNull(Http.retryAfterMs("-5"))
        assertNull(Http.retryAfterMs("Wed, 21 Oct 2026 07:28:00 GMT"))
        // Seconds that overflow as millis wrapped negative.
        assertNull(Http.retryAfterMs("9999999999999999"))
        assertNull(Http.retryAfterMs(null))
    }

    @Test fun aConfigNeverPrintsItsKey() {
        val text = AiConfig(AnthropicDialect, "", "sk-ant-secret-123", "claude-opus-5-5").toString()
        assertFalse(text, "secret" in text)
        assertTrue(text, "claude-opus-5-5" in text)
    }

    /** Malformed, truncated, oversized and oddly typed lines: events or nothing, and only StreamFailure for a reported error. */
    @Test fun parsersTakeJunk() {
        val r = Random(5)
        val good = listOf(
            """data: {"type":"content_block_delta","delta":{"type":"text_delta","text":"hi"}}""",
            """data: {"type":"message_delta","delta":{"stop_reason":"max_tokens"},"usage":{"output_tokens":99999999999}}""",
            """data: {"choices":[{"delta":{"content":"x"},"finish_reason":"length"}],"usage":{"prompt_tokens":"seven"}}""",
            """data: {"candidates":[{"content":{"parts":[{"text":"a"},{"thought":true,"text":"b"},7]},"finishReason":"MAX_TOKENS"}]}""",
            """{"message":{"content":"y"},"done":true,"eval_count":null}""",
            """data: {"choices":null,"candidates":"no","message":[],"type":5}""",
        )
        val junk = listOf("", "data:", "data: [DONE]", ": ping", "event: x", "data: {", "data: nul", "{\"done\":", "data: []", "data: \"s\"", "\u0000", "data: " + "[".repeat(5000))
        for (d in listOf(AnthropicDialect, OpenAiDialect, GeminiDialect, OllamaDialect)) {
            repeat(3000) {
                val base = (good + junk)[r.nextInt(good.size + junk.size)]
                val line = when (r.nextInt(3)) {
                    0 -> base
                    1 -> base.take(r.nextInt(base.length + 1))
                    else -> base + "x".repeat(r.nextInt(3))
                }
                try {
                    d.parse(line)
                } catch (e: StreamFailure) {
                    // A reported error; fine.
                } catch (e: Throwable) {
                    throw AssertionError("${d.id} threw $e on ${line.take(80)}", e)
                }
            }
        }
        assertEquals(listOf(ChatEvent.Text("a"), ChatEvent.Truncated), GeminiDialect.parse(good[3]))
        assertEquals(listOf(ChatEvent.Text("x"), ChatEvent.Truncated), OpenAiDialect.parse(good[2]).filter { it !is ChatEvent.Tokens })
        assertEquals(emptyList<String>(), parseModelList("{\"data\":[{\"id\":5},null,\"x\"],\"models\":{}}").filter { it != "5" })
        val huge = "{\"data\":[" + (1..20_000).joinToString(",") { "{\"id\":\"m$it\"}" } + "]}"
        assertEquals(20_000, parseModelList(huge).size)
    }
}
