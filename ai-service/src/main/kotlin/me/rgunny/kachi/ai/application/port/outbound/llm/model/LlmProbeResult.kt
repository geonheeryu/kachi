package me.rgunny.kachi.ai.application.port.outbound.llm.model

import me.rgunny.kachi.ai.domain.keyword.ExpandedKeyword
import me.rgunny.kachi.ai.domain.llm.LlmBilling
import me.rgunny.kachi.ai.domain.llm.LlmModel
import java.time.Duration

/**
 * 운영자가 지정한 모델 하나에 실제 요청을 한 번 보낸 결과.
 */
data class LlmProbeResult(
    val model: LlmModel,
    val billing: LlmBilling,
    val metadata: LlmGenerationMetadata,
    val latency: Duration,
    val expandedKeywords: List<ExpandedKeyword>
)
