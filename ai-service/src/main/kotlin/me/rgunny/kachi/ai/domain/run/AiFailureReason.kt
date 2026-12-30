package me.rgunny.kachi.ai.domain.run

import me.rgunny.kachi.ai.domain.llm.LlmFailureCode

/**
 * AI 처리 실패 사유.
 */
enum class AiFailureReason {
    TIMEOUT,
    RATE_LIMITED,

    /** 요청 본문 거부나 입력 한도 초과. */
    CLIENT_ERROR,
    SERVER_ERROR,
    NETWORK_ERROR,
    INVALID_RESPONSE,

    /** 호출 가능한 LLM 모델이 없어 요청을 보내지 못한 실패. */
    PROVIDER_UNAVAILABLE,

    /** 제공이 끝났거나 이름이 틀린 모델 호출. */
    MODEL_NOT_FOUND,

    /** 제공자 계정 문제. */
    ACCOUNT_ERROR,

    UNKNOWN;

    companion object {

        fun of(code: LlmFailureCode): AiFailureReason {
            return when (code) {
                LlmFailureCode.LLM_TIMEOUT -> TIMEOUT
                LlmFailureCode.LLM_RATE_LIMITED -> RATE_LIMITED
                LlmFailureCode.LLM_REQUEST_REJECTED,
                LlmFailureCode.LLM_INPUT_TOO_LARGE -> CLIENT_ERROR

                LlmFailureCode.LLM_SERVER_ERROR -> SERVER_ERROR
                LlmFailureCode.LLM_NETWORK_ERROR -> NETWORK_ERROR

                LlmFailureCode.LLM_INVALID_RESPONSE,
                LlmFailureCode.LLM_OUTPUT_TRUNCATED -> INVALID_RESPONSE

                LlmFailureCode.LLM_NOT_PERMITTED -> PROVIDER_UNAVAILABLE
                LlmFailureCode.LLM_MODEL_NOT_FOUND -> MODEL_NOT_FOUND

                LlmFailureCode.LLM_UNAUTHORIZED,
                LlmFailureCode.LLM_PAYMENT_REQUIRED,
                LlmFailureCode.LLM_FORBIDDEN -> ACCOUNT_ERROR

                LlmFailureCode.LLM_UNKNOWN_ERROR -> UNKNOWN
            }
        }
    }
}
