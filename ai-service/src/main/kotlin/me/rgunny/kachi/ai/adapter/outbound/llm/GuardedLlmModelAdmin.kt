package me.rgunny.kachi.ai.adapter.outbound.llm

import me.rgunny.kachi.ai.application.port.outbound.llm.LlmProviderAdminPort
import me.rgunny.kachi.ai.application.port.outbound.llm.model.LlmModelStatus
import me.rgunny.kachi.ai.application.port.outbound.llm.model.LlmProbeResult
import me.rgunny.kachi.ai.domain.keyword.AiKeyword
import me.rgunny.kachi.ai.domain.llm.LlmModel
import org.slf4j.LoggerFactory
import java.time.Clock
import java.time.Instant
import kotlin.time.measureTimedValue
import kotlin.time.toJavaDuration

/**
 * 차단 상태를 들고 있는 모델들의 상태 조회, 차단 해제, 지정한 모델 하나에 대한 실제 호출 확인(probe)을 맡는 관리자.
 */
class GuardedLlmModelAdmin(
    private val models: List<GuardedLlmModel>,
    private val clock: Clock
) : LlmProviderAdminPort {

    override fun statuses(): List<LlmModelStatus> {
        val now = Instant.now(clock)

        return models.map { it.status(now) }
    }

    override fun reset(model: LlmModel): Boolean {
        val guarded = find(model) ?: return false
        val before = guarded.status(Instant.now(clock))

        // 수동 개입은 이후 호출 결과를 해석하는 기준이 되므로 되돌리기 직전 상태를 남긴다.
        log.warn(
            "Resetting LLM model guard: model={}, circuitBreakerState={}, cooldownUntil={}, hold={}",
            before.model.qualifiedCode,
            before.circuitBreakerState,
            before.cooldownUntil,
            before.hold
        )

        guarded.reset()

        return true
    }

    override suspend fun probe(model: LlmModel): LlmProbeResult? {
        val guarded = find(model) ?: return null

        // 과금될 수 있는 수동 호출의 시작 기록
        log.info("Probing LLM model: model={}, billing={}", model.qualifiedCode, guarded.billing)

        val (result, latency) = measureTimedValue {
            guarded.expandKeyword(keyword = PROBE_KEYWORD, maxExpansions = PROBE_MAX_EXPANSIONS)
        }

        return LlmProbeResult(
            model = model,
            billing = guarded.billing,
            metadata = result.metadata,
            latency = latency.toJavaDuration(),
            expandedKeywords = result.expandedKeywords
        )
    }

    private fun find(model: LlmModel): GuardedLlmModel? = models.firstOrNull { it.model == model }

    private companion object {
        val log = LoggerFactory.getLogger(GuardedLlmModelAdmin::class.java)

        /** probe가 확장을 시켜 보는 키워드. */
        val PROBE_KEYWORD: AiKeyword = AiKeyword.of("NVIDIA")
        const val PROBE_MAX_EXPANSIONS = 3
    }
}
