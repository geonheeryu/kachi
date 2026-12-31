package me.rgunny.kachi.ai.adapter.outbound.llm

import me.rgunny.kachi.ai.application.port.outbound.llm.LlmProviderPort
import me.rgunny.kachi.ai.domain.llm.LlmFailureCode
import me.rgunny.kachi.ai.domain.llm.LlmModel
import java.time.Instant

/**
 * failover 순회의 후보.
 *
 * 차단된 후보는 호출되면 [LlmFailureCode.LLM_NOT_PERMITTED]로 실패해야 한다.
 */
interface LlmProviderCandidate : LlmProviderPort {

    val model: LlmModel

    /** 지금 호출해 볼 만한 후보인지 어림하는 함수. */
    fun isLikelyAvailable(now: Instant): Boolean

    /** 호출되지 못한 이유를 운영자에게 보여 줄 문자열로 돌려주는 함수. */
    fun blockedReason(now: Instant): String
}
