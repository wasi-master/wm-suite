package com.wasimaster.wmtranslate.engine.ai

import com.wasimaster.wmtranslate.engine.http.HttpBody
import com.wasimaster.wmtranslate.engine.http.HttpRequest
import com.wasimaster.wmtranslate.engine.http.HttpResponse
import com.wasimaster.wmtranslate.engine.http.HttpTransport
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.asFlow
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** The lifted wire formats, as the calendar uses them. */
class DialectsTest {
    private val ask = ChatRequest("system", listOf(ChatMessage(ChatRole.USER, "hi")), maxTokens = 512)

    private fun body(r: HttpRequest) = Json.parseToJsonElement((r.body as HttpBody.Json).text).jsonObject

    @Test fun anthropicSendsVersionEffortAndFallback() {
        val r = AnthropicDialect.request(AiConfig(AnthropicDialect, "", "key", "claude-opus-5-5"), ask)
        assertEquals("https://api.anthropic.com/v1/messages", r.url)
        assertEquals("key", r.headers["x-api-key"])
        assertEquals(AnthropicDialect.VERSION, r.headers["anthropic-version"])
        val b = body(r)
        assertEquals("low", b["output_config"]!!.jsonObject["effort"]!!.jsonPrimitive.content)
        assertEquals("default", b["fallbacks"]!!.jsonPrimitive.content)
        assertEquals(listOf(ChatEvent.Text("{")), AnthropicDialect.parse("""data: {"type":"content_block_delta","delta":{"type":"text_delta","text":"{"}}"""))
    }

    @Test fun openAiShapedServicesTakeTheAddressAsTyped() {
        assertEquals("https://openrouter.ai/api/v1/chat/completions", OpenAiDialect.chatUrl("openrouter.ai/api/v1"))
        assertEquals("http://192.168.1.10:1234/v1/chat/completions", OpenAiDialect.chatUrl("http://192.168.1.10:1234"))
        val r = OpenAiDialect.request(AiConfig(OpenAiDialect, "http://192.168.1.10:8080", "", "local"), ask)
        assertTrue(r.headers["Authorization"] == null)
    }

    @Test fun ollamaStreamsLinesThroughTheModel() = runBlocking {
        val http = object : HttpTransport {
            override suspend fun send(request: HttpRequest) = HttpResponse(200, emptyMap(), """{"models":[{"name":"llama3"}]}""")
            override fun lines(request: HttpRequest): Flow<String> = listOf("""{"message":{"content":"Hel"}}""", """{"message":{"content":"lo"},"done":true}""").asFlow()
        }
        val m = HttpChatModel(http, AiConfig(OllamaDialect, "http://192.168.1.10:11434", model = "llama3"))
        assertEquals("Hello", m.stream(ask).toList().filterIsInstance<ChatEvent.Text>().joinToString("") { it.delta })
    }
}
