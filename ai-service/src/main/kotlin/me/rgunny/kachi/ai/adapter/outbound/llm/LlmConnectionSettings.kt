package me.rgunny.kachi.ai.adapter.outbound.llm

import java.time.Duration

/**
 * 제공자 하나에 연결하는 데 쓰는 값.
 *
 * [apiKey]는 인증이 없는 제공자면 빈 문자열이다.
 * [toString]은 [apiKey]의 값을 싣지 않는다.
 */
data class LlmConnectionSettings(
    val baseUrl: String,
    val apiKey: String,
    val connectTimeout: Duration
) {

    override fun toString(): String {
        val maskedApiKey = if (apiKey.isBlank()) "" else MASK

        return "LlmConnectionSettings(baseUrl=$baseUrl, apiKey=$maskedApiKey, connectTimeout=$connectTimeout)"
    }

    private companion object {
        const val MASK = "***"
    }
}
