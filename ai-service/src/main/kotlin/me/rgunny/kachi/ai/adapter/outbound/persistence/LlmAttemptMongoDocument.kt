package me.rgunny.kachi.ai.adapter.outbound.persistence

import me.rgunny.kachi.ai.domain.llm.LlmAttempt
import me.rgunny.kachi.ai.domain.llm.LlmFailureCode

/**
 * 다른 document 안에 두는 모델 후보별 시도.
 */
data class LlmAttemptMongoDocument(
    val model: String,
    val failureCode: LlmFailureCode,
    val httpStatus: Int?,
    val responseExcerpt: String?
) {

    fun toDomain(): LlmAttempt {
        return LlmAttempt(
            model = model,
            failureCode = failureCode,
            httpStatus = httpStatus,
            responseExcerpt = responseExcerpt
        )
    }

    /** [responseExcerpt]를 빼고 문자열로 바꾸는 함수. */
    override fun toString(): String {
        return "LlmAttemptMongoDocument(model=$model, failureCode=$failureCode, httpStatus=$httpStatus)"
    }

    companion object {
        fun fromDomain(attempt: LlmAttempt): LlmAttemptMongoDocument {
            return LlmAttemptMongoDocument(
                model = attempt.model,
                failureCode = attempt.failureCode,
                httpStatus = attempt.httpStatus,
                responseExcerpt = attempt.responseExcerpt
            )
        }
    }
}
