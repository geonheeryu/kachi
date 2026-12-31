package me.rgunny.kachi.ai.contract

/**
 * 모델 후보 하나를 시도해 실패한 기록의 계약.
 */
data class AiLlmAttempt(
    val model: String,
    /**
     * 실패 코드(예: `LLM_INVALID_RESPONSE`).
     *
     * 코드의 종류는 버전을 올리지 않고 늘어난다.
     */
    val failureCode: String,
    /** 응답의 HTTP 상태(실패 기록에 상태가 없으면 null). */
    val httpStatus: Int?
)
