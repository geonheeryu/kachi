package me.rgunny.kachi.ai.application.port.outbound.llm

import me.rgunny.kachi.ai.application.port.outbound.llm.model.LlmModelStatus
import me.rgunny.kachi.ai.application.port.outbound.llm.model.LlmProbeResult
import me.rgunny.kachi.ai.domain.llm.LlmModel

/**
 * 모델별 호출 차단 상태 조회, 차단 해제, 모델 하나에 대한 실제 호출 확인(probe)을 맡는 출력 포트.
 */
interface LlmProviderAdminPort {

    fun statuses(): List<LlmModelStatus>

    /**
     * 모델 하나의 서킷 브레이커, cooldown, 모델 보류, 제공자 보류를 모두 푸는 함수(후보에 없는 모델이면 false).
     */
    fun reset(model: LlmModel): Boolean

    /**
     * 지정한 모델 하나를 실제로 한 번 호출해 응답 여부를 확인하는 함수(후보에 없는 모델이면 null).
     *
     * 차단 중인 모델은 호출하지 않고 [me.rgunny.kachi.ai.application.exception.LlmProviderException]을 던져야 한다.
     */
    suspend fun probe(model: LlmModel): LlmProbeResult?
}
