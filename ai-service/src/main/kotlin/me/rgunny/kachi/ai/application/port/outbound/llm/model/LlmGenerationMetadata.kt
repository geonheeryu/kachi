package me.rgunny.kachi.ai.application.port.outbound.llm.model

import me.rgunny.kachi.ai.domain.llm.LlmProvider
import me.rgunny.kachi.ai.domain.llm.PromptVersion
import me.rgunny.kachi.ai.domain.llm.TokenUsage

/**
 * LLM 생성 결과의 출처와 사용량 메타데이터.
 */
data class LlmGenerationMetadata(
    val provider: LlmProvider,
    val requestedModel: String,
    val model: String,
    val promptVersion: PromptVersion,
    val tokenUsage: TokenUsage
)
