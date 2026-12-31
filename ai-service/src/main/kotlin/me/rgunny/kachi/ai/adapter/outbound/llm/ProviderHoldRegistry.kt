package me.rgunny.kachi.ai.adapter.outbound.llm

import me.rgunny.kachi.ai.application.port.outbound.llm.model.LlmHold
import me.rgunny.kachi.ai.domain.llm.LlmFailureCode
import me.rgunny.kachi.ai.domain.llm.LlmProvider
import java.time.Instant
import java.util.concurrent.ConcurrentHashMap

/**
 * 같은 제공자의 모델 가드들이 공유하는 제공자 단위 보류 상태의 registry.
 */
class ProviderHoldRegistry {
    private val holds = ConcurrentHashMap<LlmProvider, LlmHold>()

    fun hold(provider: LlmProvider, code: LlmFailureCode, until: Instant): LlmHold {
        return holds.compute(provider) { _, current ->
            if (current == null || until.isAfter(current.until)) LlmHold(code, until) else current
        }!!
    }

    fun holdOf(provider: LlmProvider, now: Instant): LlmHold? = holds[provider]?.takeIf { it.isActive(now) }

    fun release(provider: LlmProvider) {
        holds.remove(provider)
    }
}
