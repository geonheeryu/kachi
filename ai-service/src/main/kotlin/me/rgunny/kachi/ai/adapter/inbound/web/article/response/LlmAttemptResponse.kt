package me.rgunny.kachi.ai.adapter.inbound.web.article.response

import me.rgunny.kachi.ai.domain.llm.LlmAttempt

/**
 * 모델 후보 하나를 불러 실패한 시도의 응답.
 */
data class LlmAttemptResponse(
    val model: String,
    val failureCode: String,
    val httpStatus: Int?,
    val responseExcerpt: String?
) {
    companion object {

        fun from(attempt: LlmAttempt): LlmAttemptResponse {
            return LlmAttemptResponse(
                model = attempt.model,
                failureCode = attempt.failureCode.name,
                httpStatus = attempt.httpStatus,
                responseExcerpt = attempt.responseExcerpt
            )
        }
    }
}
