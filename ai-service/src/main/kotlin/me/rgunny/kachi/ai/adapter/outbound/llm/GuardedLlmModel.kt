package me.rgunny.kachi.ai.adapter.outbound.llm

import io.github.resilience4j.circuitbreaker.CircuitBreaker
import kotlinx.coroutines.CancellationException
import me.rgunny.kachi.ai.adapter.monitoring.LlmBlockReason
import me.rgunny.kachi.ai.application.exception.LlmProviderException
import me.rgunny.kachi.ai.application.port.outbound.llm.LlmProviderPort
import me.rgunny.kachi.ai.application.port.outbound.llm.model.LlmHold
import me.rgunny.kachi.ai.application.port.outbound.llm.model.LlmKeywordExpansionResult
import me.rgunny.kachi.ai.application.port.outbound.llm.model.LlmModelStatus
import me.rgunny.kachi.ai.application.port.outbound.llm.model.LlmStorySummaryResult
import me.rgunny.kachi.ai.application.port.outbound.llm.model.PreviousStorySummary
import me.rgunny.kachi.ai.application.port.outbound.llm.model.StorySummaryArticle
import me.rgunny.kachi.ai.domain.keyword.AiKeyword
import me.rgunny.kachi.ai.domain.llm.LlmBilling
import me.rgunny.kachi.ai.domain.llm.LlmFailure
import me.rgunny.kachi.ai.domain.llm.LlmFailureCode
import me.rgunny.kachi.ai.domain.llm.LlmModel
import org.slf4j.LoggerFactory
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.util.concurrent.atomic.AtomicReference

/**
 * 모델 하나의 차단 상태를 두고 [LlmProviderPort] 위임 호출을 거르는 데코레이터.
 */
class GuardedLlmModel(
    private val delegate: LlmProviderPort,
    override val model: LlmModel,
    val billing: LlmBilling,
    private val circuitBreaker: CircuitBreaker,
    private val cooldown: LlmCooldownSettings,
    private val hold: LlmHoldSettings,
    private val providerHolds: ProviderHoldRegistry,
    private val clock: Clock
) : LlmProviderCandidate {

    /**
     * rate limit cooldown 종료 시각(걸려 있지 않으면 null).
     */
    private val cooldownUntil = AtomicReference<Instant?>(null)
    private val modelHold = AtomicReference<LlmHold?>(null)

    init {
        // 서킷 상태 전이 로그(OPEN은 warn)
        circuitBreaker.eventPublisher.onStateTransition { event ->
            val transition = "${event.stateTransition.fromState} -> ${event.stateTransition.toState}"

            if (event.stateTransition.toState == CircuitBreaker.State.OPEN) {
                log.warn("LLM model circuit breaker opened: model={}, transition={}", model.qualifiedCode, transition)
            } else {
                log.info("LLM model circuit breaker changed: model={}, transition={}", model.qualifiedCode, transition)
            }
        }
    }

    override fun fittingArticleCount(
        keywords: List<AiKeyword>,
        previousSummary: PreviousStorySummary?,
        articles: List<StorySummaryArticle>
    ): Int = delegate.fittingArticleCount(keywords, previousSummary, articles)

    override suspend fun expandKeyword(
        keyword: AiKeyword,
        maxExpansions: Int
    ): LlmKeywordExpansionResult {
        return guarded(smallestInput = true) { delegate.expandKeyword(keyword, maxExpansions) }
    }

    override suspend fun summarizeStory(
        keywords: List<AiKeyword>,
        previousSummary: PreviousStorySummary?,
        articles: List<StorySummaryArticle>
    ): LlmStorySummaryResult {
        return guarded(smallestInput = articles.size == 1) {
            delegate.summarizeStory(keywords, previousSummary, articles)
        }
    }

    override fun isLikelyAvailable(now: Instant): Boolean = exclusionReason(now) == null

    /**
     * [now]에 이 모델에 걸린 차단과 서킷 브레이커 집계의 스냅샷을 만드는 함수.
     */
    fun status(now: Instant): LlmModelStatus {
        val metrics = circuitBreaker.metrics

        return LlmModelStatus(
            model = model,
            billing = billing,
            circuitBreakerState = circuitBreaker.state.name,
            cooldownUntil = coolingDownUntil(now),
            hold = activeHold(now),
            failureRate = metrics.failureRate,
            slowCallRate = metrics.slowCallRate,
            bufferedCalls = metrics.numberOfBufferedCalls,
            successfulCalls = metrics.numberOfSuccessfulCalls,
            failedCalls = metrics.numberOfFailedCalls,
            notPermittedCalls = metrics.numberOfNotPermittedCalls
        )
    }

    /**
     * 서킷 브레이커·cooldown·모델 hold·제공자 hold를 전부 푸는 함수.
     */
    fun reset() {
        if (circuitBreaker.state != CircuitBreaker.State.CLOSED) {
            circuitBreaker.transitionToClosedState()
        }
        cooldownUntil.set(null)
        modelHold.set(null)
        providerHolds.release(model.provider)
    }

    /**
     * 후보에서 빠질 이유를 고르는 함수(빠질 이유가 없으면 null).
     */
    fun exclusionReason(now: Instant): String? {
        providerHolds.holdOf(model.provider, now)?.let { return providerHoldReason(it) }
        activeModelHold(now)?.let { return modelHoldReason(it) }
        coolingDownUntil(now)?.let { return cooldownReason(it) }

        return when (circuitBreaker.state) {
            CircuitBreaker.State.OPEN -> "open"
            CircuitBreaker.State.FORCED_OPEN -> "forced-open"
            else -> null
        }
    }

    /**
     * 지금 이 모델의 호출을 막는 차단 장치를 모두 모으는 함수(없으면 빈 집합).
     */
    fun blockReasons(now: Instant): Set<LlmBlockReason> {
        return buildSet {
            if (circuitBreaker.state in OPEN_STATES) add(LlmBlockReason.CIRCUIT_OPEN)
            if (coolingDownUntil(now) != null) add(LlmBlockReason.COOLDOWN)
            if (activeModelHold(now) != null) add(LlmBlockReason.MODEL_HOLD)
            if (providerHolds.holdOf(model.provider, now) != null) add(LlmBlockReason.PROVIDER_HOLD)
        }
    }

    override fun blockedReason(now: Instant): String = exclusionReason(now) ?: NOT_PERMITTED

    /**
     * 호출을 hold·cooldown 판정과 서킷 브레이커 집계로 감싸는 함수.
     */
    private suspend fun <T : Any> guarded(smallestInput: Boolean, call: suspend () -> T): T {
        val now = Instant.now(clock)

        // 1. hold와 cooldown이 걸려 있으면 서킷 브레이커에 닿기 전에 막는다.
        providerHolds.holdOf(model.provider, now)?.let { throw notPermitted(providerHoldReason(it)) }
        activeModelHold(now)?.let { throw notPermitted(modelHoldReason(it)) }
        coolingDownUntil(now)?.let { throw notPermitted(cooldownReason(it)) }

        // 2. permission을 얻는다(OPEN -> HALF_OPEN 전이 계기).
        if (!circuitBreaker.tryAcquirePermission()) {
            throw notPermitted(blockedReason(Instant.now(clock)))
        }

        // 3. 호출하고 걸린 시간과 함께 결과를 집계한다.
        val start = circuitBreaker.currentTimestamp
        val timestampUnit = circuitBreaker.timestampUnit

        return try {
            val result = call()
            circuitBreaker.onResult(circuitBreaker.currentTimestamp - start, timestampUnit, result)
            result
        } catch (cancellation: CancellationException) {
            circuitBreaker.releasePermission()
            throw cancellation
        } catch (failure: LlmProviderException) {
            circuitBreaker.onError(circuitBreaker.currentTimestamp - start, timestampUnit, failure)
            holdIfRateLimited(failure.failure)
            holdIfBroken(failure.failure, smallestInput)
            throw failure
        } catch (error: Throwable) {
            circuitBreaker.onError(circuitBreaker.currentTimestamp - start, timestampUnit, error)
            throw error
        }
    }

    private fun coolingDownUntil(now: Instant): Instant? = cooldownUntil.get()?.takeIf { now < it }

    private fun activeModelHold(now: Instant): LlmHold? = modelHold.get()?.takeIf { it.isActive(now) }

    private fun activeHold(now: Instant): LlmHold? = providerHolds.holdOf(model.provider, now) ?: activeModelHold(now)

    private fun cooldownReason(until: Instant): String = "cooldown(until=$until)"

    private fun modelHoldReason(hold: LlmHold): String = "model-hold(code=${hold.code.code}, until=${hold.until})"

    private fun providerHoldReason(hold: LlmHold): String = "provider-hold(code=${hold.code.code}, until=${hold.until})"

    /**
     * rate limit 응답을 받은 모델에 cooldown을 거는 함수.
     */
    private fun holdIfRateLimited(failure: LlmFailure) {
        if (failure.code != LlmFailureCode.LLM_RATE_LIMITED) {
            return
        }

        val duration = failure.retryAfterMillis
            ?.let { minOf(Duration.ofMillis(it), cooldown.max) }
            ?: cooldown.default
        val until = Instant.now(clock).plus(duration)
        val applied = cooldownUntil.updateAndGet { current ->
            if (current == null || until.isAfter(current)) until else current
        }

        log.warn(
            "LLM model is cooling down after rate limit: model={}, until={}, source={}",
            model.qualifiedCode,
            applied,
            if (failure.retryAfterMillis == null) "default" else "retry-after"
        )
    }

    /**
     * 한 건으로 확정되는 구성상 장애에 모델이나 제공자의 hold를 거는 함수.
     */
    private fun holdIfBroken(failure: LlmFailure, smallestInput: Boolean) {
        val until = Instant.now(clock).plus(hold.reprobeAfter)

        if (failure.holdsModel || (smallestInput && failure.code == LlmFailureCode.LLM_INPUT_TOO_LARGE)) {
            val applied = modelHold.updateAndGet { current ->
                if (current == null || until.isAfter(current.until)) LlmHold(failure.code, until) else current
            }
            log.warn("LLM model is on hold: model={}, code={}, until={}", model.qualifiedCode, failure.code.code, applied?.until)
        }
        if (failure.holdsProvider) {
            val applied = providerHolds.hold(model.provider, failure.code, until)
            log.warn(
                "LLM provider is on hold: provider={}, model={}, code={}, until={}",
                model.provider.code,
                model.qualifiedCode,
                failure.code.code,
                applied.until
            )
        }
    }

    private fun notPermitted(reason: String): LlmProviderException {
        return LlmProviderException(
            LlmFailure(
                code = LlmFailureCode.LLM_NOT_PERMITTED,
                model = model,
                message = "${LlmFailureCode.LLM_NOT_PERMITTED.defaultMessage}: $reason"
            )
        )
    }

    private companion object {
        val log = LoggerFactory.getLogger(GuardedLlmModel::class.java)
        const val NOT_PERMITTED = "not-permitted"
        val OPEN_STATES = setOf(CircuitBreaker.State.OPEN, CircuitBreaker.State.FORCED_OPEN)
    }
}
