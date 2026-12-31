package me.rgunny.kachi.ai.adapter.inbound.web

import me.rgunny.kachi.ai.application.port.outbound.llm.model.LlmProbeResult

/**
 * 운영자가 지정한 모델 하나에 실제 요청을 한 번 보낸 결과의 응답.
 */
data class LlmProbeResponse(
    val model: String,
    val provider: String,
    val billing: String,
    val requestedModel: String,
    val servedModel: String,
    val promptVersion: String,
    val latencyMillis: Long,
    val inputTokens: Int,
    val outputTokens: Int,
    val expandedKeywords: List<String>
) {
    companion object {

        fun from(result: LlmProbeResult): LlmProbeResponse {
            return LlmProbeResponse(
                model = result.model.name,
                provider = result.model.provider.code,
                billing = result.billing.name,
                requestedModel = result.metadata.requestedModel,
                servedModel = result.metadata.model,
                promptVersion = result.metadata.promptVersion.value,
                latencyMillis = result.latency.toMillis(),
                inputTokens = result.metadata.tokenUsage.inputTokens,
                outputTokens = result.metadata.tokenUsage.outputTokens,
                expandedKeywords = result.expandedKeywords.map { it.value }
            )
        }
    }
}
