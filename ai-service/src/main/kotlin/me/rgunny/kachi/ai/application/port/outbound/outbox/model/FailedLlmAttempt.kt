package me.rgunny.kachi.ai.application.port.outbound.outbox.model

import me.rgunny.kachi.ai.domain.llm.LlmAttempt

/**
 * 이벤트가 싣는 모델 후보 하나의 실패한 시도.
 *
 * 응답의 앞부분은 기사 본문이 섞일 수 있어 싣지 않는다.
 */
data class FailedLlmAttempt(
    val model: String,
    val failureCode: String,
    val httpStatus: Int?
) {
    companion object {
        fun from(attempt: LlmAttempt): FailedLlmAttempt {
            return FailedLlmAttempt(
                model = attempt.model,
                failureCode = attempt.failureCode.code,
                httpStatus = attempt.httpStatus
            )
        }
    }
}
