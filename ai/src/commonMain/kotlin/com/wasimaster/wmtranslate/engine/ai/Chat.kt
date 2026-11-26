package com.wasimaster.wmtranslate.engine.ai

import kotlinx.coroutines.flow.Flow

enum class ChatRole { USER, ASSISTANT }

data class ChatMessage(val role: ChatRole, val text: String)

/**
 * One request to a language model. [effort] is a hint for how hard to think: `low` for a
 * translation, `medium` for an explanation. Each dialect maps it to what its service takes.
 */
data class ChatRequest(
    val system: String,
    val messages: List<ChatMessage>,
    /** Null leaves the ceiling to the service. */
    val maxTokens: Int? = null,
    val effort: String = "low",
    /** The feature that asked, for the network log and the usage meter. */
    val feature: String = "text",
)

sealed interface ChatEvent {
    /** More of the answer. */
    data class Text(val delta: String) : ChatEvent
    /** Token totals as the service reports them; a later report replaces an earlier one. */
    data class Tokens(val input: Int?, val output: Int?) : ChatEvent
    /** The answer stopped at the token ceiling. */
    data object Truncated : ChatEvent
    /** The model declined. Text sent before this is not an answer. */
    data class Refused(val reason: String?) : ChatEvent
    /** A server-side fallback took over; the model that answers from here. */
    data class SwitchedModel(val model: String) : ChatEvent
}

/** A model that streams its answer. Cold: nothing is sent until collected. */
interface ChatModel {
    val model: String
    fun stream(request: ChatRequest): Flow<ChatEvent>
    /** The model ids the service offers, for the editor's picker. */
    suspend fun models(): List<String>
}

/** A failure the service reported inside a stream, after a successful status. */
class StreamFailure(message: String) : Exception(message)
