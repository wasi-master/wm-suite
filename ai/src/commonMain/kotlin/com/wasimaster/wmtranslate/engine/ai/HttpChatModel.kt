package com.wasimaster.wmtranslate.engine.ai

import com.wasimaster.wmtranslate.engine.http.HttpException
import com.wasimaster.wmtranslate.engine.http.HttpTransport
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow

/** A [ChatModel] reached over HTTP in one of the [Dialect]s. */
class HttpChatModel(private val http: HttpTransport, val config: AiConfig) : ChatModel {
    override val model: String get() = config.model

    override fun stream(request: ChatRequest): Flow<ChatEvent> = flow {
        http.lines(config.dialect.request(config, request)).collect { line ->
            config.dialect.parse(line).forEach { emit(it) }
        }
    }

    override suspend fun models(): List<String> {
        val response = http.send(config.dialect.modelsRequest(config))
        if (!response.ok) throw HttpException(response.status, response.body.take(500))
        return config.dialect.parseModels(response.body)
    }
}
