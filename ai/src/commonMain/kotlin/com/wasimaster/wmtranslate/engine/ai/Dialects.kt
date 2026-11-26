package com.wasimaster.wmtranslate.engine.ai

import com.wasimaster.wmtranslate.engine.http.HttpBody
import com.wasimaster.wmtranslate.engine.http.HttpRequest
import com.wasimaster.wmtranslate.engine.http.NetTag
import com.wasimaster.wmtranslate.engine.http.Uri
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject

/** Where and how to reach one model: what a provider row holds. */
data class AiConfig(
    val dialect: Dialect,
    /** The service's root, or the address the person typed for a server of their own. */
    val baseUrl: String,
    val apiKey: String = "",
    val model: String = "",
    /** Which row asked, for the network log. */
    val provider: String? = null,
    /** OpenAI's own names for things (usage totals, the output ceiling's new name). */
    val openAiHost: Boolean = false,
) {
    /** The data class default printed the key into any log or crash report that showed a config. */
    override fun toString(): String =
        "AiConfig(dialect=${dialect.id}, baseUrl=$baseUrl, apiKey=${if (apiKey.isEmpty()) "" else "<redacted>"}, model=$model, provider=$provider, openAiHost=$openAiHost)"
}

/**
 * One wire format. Each is pure: it builds the request and reads one line of the answer, so
 * the formats are tested without a network.
 */
interface Dialect {
    val id: String
    fun request(config: AiConfig, chat: ChatRequest): HttpRequest
    /** The events in one line of the streamed answer: an SSE line or an NDJSON object. */
    fun parse(line: String): List<ChatEvent>
    fun modelsRequest(config: AiConfig): HttpRequest
    fun parseModels(body: String): List<String> = parseModelList(body)
}

private val json = Json { ignoreUnknownKeys = true; isLenient = true }

private fun obj(text: String): JsonObject? = runCatching { json.parseToJsonElement(text) as? JsonObject }.getOrNull()
private fun JsonObject.str(key: String): String? = (this[key] as? JsonPrimitive)?.contentOrNull
private fun JsonObject.int(key: String): Int? = (this[key] as? JsonPrimitive)?.intOrNull
private fun JsonObject.o(key: String): JsonObject? = this[key] as? JsonObject
private fun JsonObject.a(key: String): JsonArray? = this[key] as? JsonArray

/** The data of one server-sent event line, or null for comments, event names and the end mark. */
fun sseData(line: String): String? {
    if (!line.startsWith("data:")) return null
    val payload = line.removePrefix("data:").trim()
    return payload.takeIf { it.isNotEmpty() && it != "[DONE]" }
}

/** Ids from a model list: OpenAI's and Anthropic's `data[].id`, Gemini's and Ollama's `models[].name`. */
fun parseModelList(body: String): List<String> {
    val root = obj(body) ?: return emptyList()
    fun ids(key: String, field: String) = root.a(key).orEmpty().mapNotNull { (it as? JsonObject)?.str(field) }
    return (ids("data", "id") + ids("models", "name")).map { it.removePrefix("models/") }.distinct().sorted()
}

private fun tag(config: AiConfig, chat: ChatRequest?, url: String) =
    NetTag(chat?.feature ?: "settings", config.provider, Uri.parseOrNull(url)?.path)

/**
 * Anthropic's Messages API at version 2026-10-21. Sampling settings are gone in that version,
 * so none are sent; effort goes in `output_config` on the models that take it, and the newest
 * models get Anthropic's server-side fallback so a declined request is retried there.
 */
object AnthropicDialect : Dialect {
    override val id = "anthropic"
    const val ROOT = "https://api.anthropic.com"
    const val VERSION = "2026-10-21"
    const val FALLBACK_BETA = "server-side-fallback-2026-07-01"
    /** A ceiling every current model accepts; a translation rarely needs a tenth of it. */
    const val DEFAULT_MAX_TOKENS = 16_000

    private val VERSIONED = Regex("""claude-(opus|sonnet|haiku)-(\d+)(?:-(\d)(?!\d))?""")

    /** 45 for 4.5, 50 for 5; null for a name that does not follow the pattern. */
    private fun version(model: String): Pair<String, Int>? = VERSIONED.find(model.lowercase())?.let {
        it.groupValues[1] to it.groupValues[2].toInt() * 10 + (it.groupValues[3].toIntOrNull() ?: 0)
    }

    /** Whether the model reads `output_config.effort`: Opus 4.5, the 4.6 family and everything since. */
    fun takesEffort(model: String): Boolean {
        val name = model.lowercase()
        if ("fable" in name || "mythos" in name) return true
        val (tier, v) = version(name) ?: return false
        return v >= 46 || (tier == "opus" && v >= 45)
    }

    /** The models Anthropic's server-side fallback covers. */
    fun takesFallback(model: String): Boolean {
        val name = model.lowercase()
        if (name.startsWith("claude-fable-5")) return true
        val (tier, v) = version(name) ?: return false
        return (tier == "opus" && v >= 50) || (tier == "sonnet" && v >= 55)
    }

    private fun headers(config: AiConfig, model: String?) = buildMap {
        put("x-api-key", config.apiKey)
        put("anthropic-version", VERSION)
        if (model != null && takesFallback(model)) put("anthropic-beta", FALLBACK_BETA)
        // Anthropic answers a browser's CORS request only when it says it is one, knowingly: the
        // key is the person's own, typed into their own browser.
        if (com.wasimaster.wmsuite.platform.runsInBrowser) put("anthropic-dangerous-direct-browser-access", "true")
    }

    override fun request(config: AiConfig, chat: ChatRequest): HttpRequest {
        val url = config.baseUrl.ifBlank { ROOT }.trimEnd('/') + "/v1/messages"
        val body = buildJsonObject {
            put("model", config.model)
            put("max_tokens", chat.maxTokens ?: DEFAULT_MAX_TOKENS)
            put("stream", true)
            if (chat.system.isNotBlank()) put("system", chat.system)
            if (takesEffort(config.model)) putJsonObject("output_config") { put("effort", chat.effort) }
            if (takesFallback(config.model)) put("fallbacks", "default")
            putJsonArray("messages") {
                chat.messages.forEach { m ->
                    add(buildJsonObject { put("role", if (m.role == ChatRole.USER) "user" else "assistant"); put("content", m.text) })
                }
            }
        }
        return HttpRequest("POST", url, headers(config, config.model), HttpBody.Json(body.toString()), tag(config, chat, url), timeoutMs = 120_000)
    }

    override fun parse(line: String): List<ChatEvent> {
        val event = sseData(line)?.let(::obj) ?: return emptyList()
        return when (event.str("type")) {
            "message_start" -> listOfNotNull(event.o("message")?.o("usage")?.let { ChatEvent.Tokens(it.int("input_tokens"), it.int("output_tokens")) })
            "content_block_start" -> {
                val block = event.o("content_block") ?: return emptyList()
                // A fallback block marks where another model took over, on the same stream.
                if (block.str("type") == "fallback") listOf(ChatEvent.SwitchedModel(block.o("to")?.str("model").orEmpty())) else emptyList()
            }
            "content_block_delta" -> {
                val delta = event.o("delta") ?: return emptyList()
                if (delta.str("type") == "text_delta") listOf(ChatEvent.Text(delta.str("text").orEmpty())) else emptyList()
            }
            "message_delta" -> buildList {
                event.o("usage")?.let { add(ChatEvent.Tokens(it.int("input_tokens"), it.int("output_tokens"))) }
                when (event.o("delta")?.str("stop_reason")) {
                    "max_tokens" -> add(ChatEvent.Truncated)
                    "refusal" -> add(ChatEvent.Refused(event.o("delta")?.o("stop_details")?.str("category")))
                }
            }
            "error" -> throw StreamFailure(event.o("error")?.str("message") ?: "The service stopped with an error")
            else -> emptyList()
        }
    }

    override fun modelsRequest(config: AiConfig): HttpRequest {
        val url = config.baseUrl.ifBlank { ROOT }.trimEnd('/') + "/v1/models?limit=1000"
        return HttpRequest("GET", url, headers(config, null), tag = tag(config, null, url))
    }
}

/**
 * OpenAI's chat-completions shape, which OpenAI, xAI, DeepSeek, LM Studio, llama.cpp, vLLM,
 * OpenRouter, Groq and most gateways speak. [chatUrl] decides where it goes.
 */
object OpenAiDialect : Dialect {
    override val id = "openai"
    private val REASONING = listOf("gpt-5", "gpt-6", "o1", "o3", "o4")

    /**
     * The chat-completions address from what the person typed: a bare host, the root with its
     * version segment (`/v1`, `/api/v1`, `/openai/v1`), or the whole path from a README. A bare
     * host gets `/v1`, where llama-server, Ollama, LM Studio, vLLM and LocalAI all serve it.
     */
    fun chatUrl(base: String): String {
        val raw = base.trim().trimEnd('/')
        require(raw.isNotEmpty()) { "No server address" }
        val withScheme = when {
            raw.startsWith("http://", true) || raw.startsWith("https://", true) -> raw
            "://" !in raw -> "https://$raw"
            else -> throw IllegalArgumentException("Only http:// and https:// addresses work")
        }
        if (withScheme.endsWith("/chat/completions", true)) return withScheme
        val path = withScheme.substringAfter("://").substringAfter('/', "")
        return (if (path.isEmpty()) "$withScheme/v1" else withScheme) + "/chat/completions"
    }

    private fun reasoningModel(model: String): Boolean {
        val name = model.lowercase().substringAfterLast('/')
        return REASONING.any { name.startsWith(it) }
    }

    private fun headers(config: AiConfig) = if (config.apiKey.isBlank()) emptyMap() else mapOf("Authorization" to "Bearer ${config.apiKey}")

    override fun request(config: AiConfig, chat: ChatRequest): HttpRequest {
        val url = chatUrl(config.baseUrl)
        val body = buildJsonObject {
            if (config.model.isNotBlank()) put("model", config.model)
            put("stream", true)
            // OpenAI's reasoning models refuse the old name for the ceiling.
            chat.maxTokens?.let { put(if (config.openAiHost) "max_completion_tokens" else "max_tokens", it) }
            if (config.openAiHost) putJsonObject("stream_options") { put("include_usage", true) }
            if (config.openAiHost && reasoningModel(config.model)) put("reasoning_effort", chat.effort)
            putJsonArray("messages") {
                if (chat.system.isNotBlank()) add(buildJsonObject { put("role", "system"); put("content", chat.system) })
                chat.messages.forEach { m ->
                    add(buildJsonObject { put("role", if (m.role == ChatRole.USER) "user" else "assistant"); put("content", m.text) })
                }
            }
        }
        return HttpRequest("POST", url, headers(config), HttpBody.Json(body.toString()), tag(config, chat, url), timeoutMs = 120_000)
    }

    override fun parse(line: String): List<ChatEvent> {
        val event = sseData(line)?.let(::obj) ?: return emptyList()
        event.o("error")?.let { throw StreamFailure(it.str("message") ?: it.str("detail") ?: "The service stopped with an error") }
        return buildList {
            event.o("usage")?.let { add(ChatEvent.Tokens(it.int("prompt_tokens"), it.int("completion_tokens"))) }
            val choice = event.a("choices")?.firstOrNull() as? JsonObject ?: return@buildList
            choice.o("delta")?.str("content")?.takeIf { it.isNotEmpty() }?.let { add(ChatEvent.Text(it)) }
            when (choice.str("finish_reason")) {
                "length" -> add(ChatEvent.Truncated)
                "content_filter" -> add(ChatEvent.Refused("content_filter"))
            }
        }
    }

    override fun modelsRequest(config: AiConfig): HttpRequest {
        val url = chatUrl(config.baseUrl).removeSuffix("/chat/completions") + "/models"
        return HttpRequest("GET", url, headers(config), tag = tag(config, null, url))
    }
}

/** Google's Gemini API, streamed as server-sent events. */
object GeminiDialect : Dialect {
    override val id = "gemini"
    const val ROOT = "https://generativelanguage.googleapis.com"

    /** As near to no thinking as each generation allows: none on 2.5 Flash, the lowest level from 3 on. */
    private fun thinking(model: String): JsonObject? {
        val name = model.lowercase()
        return when {
            "2.5" in name && "pro" !in name -> buildJsonObject { put("thinkingBudget", 0) }
            "2.5" in name || "2.0" in name || "1.5" in name -> null
            else -> buildJsonObject { put("thinkingLevel", if ("pro" in name) "low" else "minimal") }
        }
    }

    override fun request(config: AiConfig, chat: ChatRequest): HttpRequest {
        val url = config.baseUrl.ifBlank { ROOT }.trimEnd('/') + "/v1beta/models/${config.model}:streamGenerateContent?alt=sse"
        val body = buildJsonObject {
            if (chat.system.isNotBlank()) putJsonObject("systemInstruction") { putJsonArray("parts") { add(buildJsonObject { put("text", chat.system) }) } }
            putJsonArray("contents") {
                chat.messages.forEach { m ->
                    add(buildJsonObject {
                        put("role", if (m.role == ChatRole.USER) "user" else "model")
                        putJsonArray("parts") { add(buildJsonObject { put("text", m.text) }) }
                    })
                }
            }
            putJsonObject("generationConfig") {
                chat.maxTokens?.let { put("maxOutputTokens", it) }
                thinking(config.model)?.let { put("thinkingConfig", it) }
            }
        }
        return HttpRequest("POST", url, mapOf("x-goog-api-key" to config.apiKey), HttpBody.Json(body.toString()), tag(config, chat, url), timeoutMs = 120_000)
    }

    override fun parse(line: String): List<ChatEvent> {
        val event = sseData(line)?.let(::obj) ?: return emptyList()
        event.o("error")?.let { throw StreamFailure(it.str("message") ?: "The service stopped with an error") }
        return buildList {
            event.o("promptFeedback")?.str("blockReason")?.let { add(ChatEvent.Refused(it)) }
            event.o("usageMetadata")?.let { meta ->
                val written = (meta.int("candidatesTokenCount") ?: 0) + (meta.int("thoughtsTokenCount") ?: 0)
                add(ChatEvent.Tokens(meta.int("promptTokenCount"), written))
            }
            val candidate = event.a("candidates")?.firstOrNull() as? JsonObject ?: return@buildList
            candidate.o("content")?.a("parts")?.forEach { part ->
                val p = part as? JsonObject ?: return@forEach
                if ((p["thought"] as? JsonPrimitive)?.contentOrNull == "true") return@forEach
                p.str("text")?.takeIf { it.isNotEmpty() }?.let { add(ChatEvent.Text(it)) }
            }
            when (candidate.str("finishReason")) {
                "MAX_TOKENS" -> add(ChatEvent.Truncated)
                "SAFETY", "PROHIBITED_CONTENT", "BLOCKLIST", "SPII", "RECITATION" -> add(ChatEvent.Refused(candidate.str("finishReason")))
            }
        }
    }

    override fun modelsRequest(config: AiConfig): HttpRequest {
        val url = config.baseUrl.ifBlank { ROOT }.trimEnd('/') + "/v1beta/models?pageSize=1000"
        return HttpRequest("GET", url, mapOf("x-goog-api-key" to config.apiKey), tag = tag(config, null, url))
    }
}

/** Ollama's own chat API, which streams one JSON object per line. */
object OllamaDialect : Dialect {
    override val id = "ollama"

    private fun base(config: AiConfig): String {
        val raw = config.baseUrl.trim().trimEnd('/')
        require(raw.isNotEmpty()) { "No server address" }
        return if ("://" in raw) raw else "http://$raw"
    }

    private fun headers(config: AiConfig) = if (config.apiKey.isBlank()) emptyMap() else mapOf("Authorization" to "Bearer ${config.apiKey}")

    override fun request(config: AiConfig, chat: ChatRequest): HttpRequest {
        val url = base(config) + "/api/chat"
        val body = buildJsonObject {
            put("model", config.model)
            put("stream", true)
            // A translation wants the answer, not a think block before it.
            if (chat.effort == "low") put("think", false)
            chat.maxTokens?.let { n -> putJsonObject("options") { put("num_predict", n) } }
            putJsonArray("messages") {
                if (chat.system.isNotBlank()) add(buildJsonObject { put("role", "system"); put("content", chat.system) })
                chat.messages.forEach { m ->
                    add(buildJsonObject { put("role", if (m.role == ChatRole.USER) "user" else "assistant"); put("content", m.text) })
                }
            }
        }
        return HttpRequest("POST", url, headers(config), HttpBody.Json(body.toString()), tag(config, chat, url), timeoutMs = 300_000)
    }

    override fun parse(line: String): List<ChatEvent> {
        val event = obj(line.trim()) ?: return emptyList()
        event.str("error")?.takeIf { it.isNotBlank() }?.let { throw StreamFailure(it) }
        return buildList {
            event.o("message")?.str("content")?.takeIf { it.isNotEmpty() }?.let { add(ChatEvent.Text(it)) }
            if (event.str("done") == "true") add(ChatEvent.Tokens(event.int("prompt_eval_count"), event.int("eval_count")))
            if (event.str("done_reason") == "length") add(ChatEvent.Truncated)
        }
    }

    override fun modelsRequest(config: AiConfig): HttpRequest {
        val url = base(config) + "/api/tags"
        return HttpRequest("GET", url, headers(config), tag = tag(config, null, url))
    }
}
