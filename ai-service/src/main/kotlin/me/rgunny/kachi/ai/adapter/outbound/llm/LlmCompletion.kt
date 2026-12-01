package me.rgunny.kachi.ai.adapter.outbound.llm

import me.rgunny.kachi.ai.domain.llm.TokenUsage

/**
 * 생성 응답 하나의 내용.
 *
 * [text]는 응답에 생성 결과가 없으면 null이다.
 * [servedModel]은 응답이 보고한 모델 이름이고, 보고하지 않으면 null이다.
 * [usage]는 응답이 보고하지 않은 항목을 0으로 채운 값이다.
 */
data class LlmCompletion(
    val text: String?,
    val servedModel: String?,
    val usage: TokenUsage
)
