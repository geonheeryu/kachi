package me.rgunny.kachi.ai.fake

import me.rgunny.kachi.ai.application.port.outbound.llm.LlmProviderAdminPort
import me.rgunny.kachi.ai.application.port.outbound.llm.model.LlmModelStatus
import me.rgunny.kachi.ai.application.port.outbound.llm.model.LlmProbeResult
import me.rgunny.kachi.ai.domain.llm.LlmModel
import me.rgunny.kachi.ai.fixture.AiTestFixture

/**
 * 지정한 모델 상태를 돌려주는 admin 포트 fake.
 */
class FakeLlmProviderAdminPort : LlmProviderAdminPort {
    var statuses: List<LlmModelStatus> = emptyList()
    val resetModels: MutableList<LlmModel> = mutableListOf()
    val probedModels: MutableList<LlmModel> = mutableListOf()
    var probeResult: LlmProbeResult = AiTestFixture.llmProbeResult()
    var probeFailure: Throwable? = null

    override fun statuses(): List<LlmModelStatus> = statuses

    override fun reset(model: LlmModel): Boolean {
        resetModels.add(model)

        return statuses.any { it.model == model }
    }

    override suspend fun probe(model: LlmModel): LlmProbeResult? {
        probedModels.add(model)

        if (statuses.none { it.model == model }) {
            return null
        }
        probeFailure?.let { throw it }

        return probeResult.copy(model = model)
    }
}
