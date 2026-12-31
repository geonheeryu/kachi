package me.rgunny.kachi.ai.adapter.outbound.llm.openai.dto

import com.fasterxml.jackson.annotation.JsonInclude

/**
 * chat completions 요청 본문.
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
data class OpenAiChatRequest(
    val model: String,
    val messages: List<OpenAiChatMessage>,
    val temperature: Double = 0.2,
    val max_tokens: Int = 512,
    val response_format: OpenAiResponseFormat? = null,
    val reasoning_effort: String? = null,
    val thinking: OpenAiThinking? = null
)

data class OpenAiChatMessage(
    val role: String,
    val content: String
)

/**
 * 응답 형식 지정.
 */
data class OpenAiResponseFormat(
    val type: String
) {
    companion object {
        val JSON_OBJECT = OpenAiResponseFormat(type = "json_object")
    }
}

/**
 * 사고(thinking) 켜기·끄기 지정.
 */
data class OpenAiThinking(
    val type: String
)
