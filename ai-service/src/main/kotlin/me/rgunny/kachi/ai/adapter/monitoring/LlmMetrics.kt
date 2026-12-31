package me.rgunny.kachi.ai.adapter.monitoring

import io.micrometer.core.instrument.Counter
import io.micrometer.core.instrument.Gauge
import io.micrometer.core.instrument.MeterRegistry
import java.time.Duration
import me.rgunny.kachi.ai.domain.llm.LlmFailureCode
import me.rgunny.kachi.ai.domain.llm.LlmModel
import me.rgunny.kachi.ai.domain.llm.LlmUse
import me.rgunny.kachi.ai.domain.llm.TokenUsage
import org.springframework.stereotype.Component

/**
 * LLM 호출, token 사용량, 모델 차단 상태를 [AiMetricContract]대로 기록하는 recorder.
 *
 * model tag는 [LlmModel] 상수 이름이다.
 * 값 1로 처음 생긴 counter 시리즈의 첫 건은 Prometheus `increase()`가 세지 못한다.
 */
@Component
class LlmMetrics(
    private val registry: MeterRegistry
) {

    fun recordCallSucceeded(model: LlmModel, use: LlmUse, elapsed: Duration) {
        callCounter(model, use, AiMetricContract.CALL_SUCCESS, AiMetricContract.CALL_FAILURE_CODE_NONE).increment()
        recordCallDuration(model, use, AiMetricContract.CALL_SUCCESS, elapsed)
    }

    fun recordCallFailed(model: LlmModel, use: LlmUse, code: LlmFailureCode, elapsed: Duration) {
        val result = failureResult(code)

        callCounter(model, use, result, code.name).increment()
        recordCallDuration(model, use, result, elapsed)
    }

    /**
     * 응답 하나의 token 사용량을 더하는 함수.
     */
    fun recordUsage(model: LlmModel, use: LlmUse, usage: TokenUsage, reported: Boolean) {
        tokenCounter(model, use, AiMetricContract.TOKENS_INPUT).increment(usage.inputTokens.toDouble())
        tokenCounter(model, use, AiMetricContract.TOKENS_OUTPUT).increment(usage.outputTokens.toDouble())

        if (!reported) {
            usageUnknownCounter(model).increment()
        }
    }

    /**
     * 입력 글자 하나가 차지한 token 수를 기록하는 함수.
     */
    fun recordTokensPerChar(model: LlmModel, inputTokens: Int, inputChars: Int) {
        registry.summary(AiMetricContract.LLM_TOKENS_PER_CHAR, AiMetricContract.TAG_MODEL, model.name)
            .record(inputTokens.toDouble() / inputChars)
    }

    fun recordInputTruncated(model: LlmModel) {
        inputTruncatedCounter(model).increment()
    }

    /**
     * 후보 하나의 호출 결과 counter를 0으로 등록하는 함수.
     */
    fun registerCalls(model: LlmModel, use: LlmUse) {
        callCounter(model, use, AiMetricContract.CALL_SUCCESS, AiMetricContract.CALL_FAILURE_CODE_NONE)
        LlmFailureCode.entries.forEach { code -> callCounter(model, use, failureResult(code), code.name) }
    }

    /**
     * 후보 하나의 token counter와 입력 잘림 counter를 0으로 등록하는 함수.
     */
    fun registerUsage(model: LlmModel, use: LlmUse) {
        tokenCounter(model, use, AiMetricContract.TOKENS_INPUT)
        tokenCounter(model, use, AiMetricContract.TOKENS_OUTPUT)
        usageUnknownCounter(model)
        inputTruncatedCounter(model)
    }

    /**
     * 모델 하나의 차단 상태 gauge를 이유마다 등록하는 함수.
     *
     * [blockReasons]는 scrape 때마다 불리므로 메모리의 상태만 읽어야 한다.
     */
    fun registerModelBlocked(model: LlmModel, blockReasons: () -> Set<LlmBlockReason>) {
        LlmBlockReason.entries.forEach { reason ->
            Gauge.builder(AiMetricContract.LLM_MODEL_BLOCKED) { if (reason in blockReasons()) 1.0 else 0.0 }
                .tag(AiMetricContract.TAG_MODEL, model.name)
                .tag(AiMetricContract.TAG_REASON, blockReasonTag(reason))
                .register(registry)
        }
    }

    /**
     * 용도 하나에서 지금 호출할 수 있는 후보 수의 gauge를 등록하는 함수.
     *
     * [count]는 scrape 때마다 불리므로 메모리의 상태만 읽어야 한다.
     */
    fun registerCandidatesAvailable(use: LlmUse, count: () -> Int) {
        Gauge.builder(AiMetricContract.LLM_CANDIDATES_AVAILABLE) { count() }
            .tag(AiMetricContract.TAG_USE, use.name)
            .register(registry)
    }

    private fun recordCallDuration(model: LlmModel, use: LlmUse, result: String, elapsed: Duration) {
        registry.timer(
            AiMetricContract.LLM_CALL_DURATION,
            AiMetricContract.TAG_MODEL, model.name,
            AiMetricContract.TAG_USE, use.name,
            AiMetricContract.TAG_RESULT, result
        ).record(elapsed)
    }

    private fun failureResult(code: LlmFailureCode): String {
        return if (code == LlmFailureCode.LLM_NOT_PERMITTED) {
            AiMetricContract.CALL_NOT_PERMITTED
        } else {
            AiMetricContract.CALL_FAILED
        }
    }

    private fun blockReasonTag(reason: LlmBlockReason): String {
        return when (reason) {
            LlmBlockReason.CIRCUIT_OPEN -> AiMetricContract.BLOCKED_CIRCUIT_OPEN
            LlmBlockReason.COOLDOWN -> AiMetricContract.BLOCKED_COOLDOWN
            LlmBlockReason.MODEL_HOLD -> AiMetricContract.BLOCKED_MODEL_HOLD
            LlmBlockReason.PROVIDER_HOLD -> AiMetricContract.BLOCKED_PROVIDER_HOLD
        }
    }

    private fun callCounter(model: LlmModel, use: LlmUse, result: String, failureCode: String): Counter {
        return registry.counter(
            AiMetricContract.LLM_CALL,
            AiMetricContract.TAG_MODEL, model.name,
            AiMetricContract.TAG_USE, use.name,
            AiMetricContract.TAG_RESULT, result,
            AiMetricContract.TAG_FAILURE_CODE, failureCode
        )
    }

    private fun tokenCounter(model: LlmModel, use: LlmUse, type: String): Counter {
        return registry.counter(
            AiMetricContract.LLM_TOKENS,
            AiMetricContract.TAG_MODEL, model.name,
            AiMetricContract.TAG_USE, use.name,
            AiMetricContract.TAG_TYPE, type
        )
    }

    private fun usageUnknownCounter(model: LlmModel): Counter {
        return registry.counter(AiMetricContract.LLM_USAGE_UNKNOWN, AiMetricContract.TAG_MODEL, model.name)
    }

    private fun inputTruncatedCounter(model: LlmModel): Counter {
        return registry.counter(AiMetricContract.LLM_INPUT_TRUNCATED, AiMetricContract.TAG_MODEL, model.name)
    }
}
