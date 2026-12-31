package me.rgunny.kachi.ai.application.exception

import me.rgunny.kachi.ai.domain.llm.LlmFailure
import me.rgunny.kachi.ai.domain.llm.LlmFailureAttribution

/**
 * LLM 호출 실패를 분류 결과와 함께 전달하는 예외.
 */
class LlmProviderException(
    val failure: LlmFailure,
    cause: Throwable? = null,
    val attempts: List<LlmFailure> = listOf(failure)
) : AiException(
    errorCode = AiCommonErrorCode.LLM_PROVIDER_CALL_FAILED,
    message = "${failure.code.code} ${failure.message} (provider=${failure.providerCode})",
    cause = cause
) {
    init {
        require(attempts.isNotEmpty()) { "LLM 실패 예외는 시도 기록이 하나 이상이어야 합니다" }
    }

    /**
     * 시도한 후보 전부가 이 키워드의 입력 탓으로 끝났는지.
     */
    val allInput: Boolean
        get() = attempts.all { it.attribution == LlmFailureAttribution.INPUT }

    /**
     * 시도한 후보 가운데 하나라도 입력의 양이 한도를 넘어 실패했는지.
     */
    val inputTooLarge: Boolean
        get() = attempts.any { it.attribution == LlmFailureAttribution.BUDGET }
}
