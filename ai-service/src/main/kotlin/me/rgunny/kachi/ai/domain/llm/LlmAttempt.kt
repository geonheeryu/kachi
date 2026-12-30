package me.rgunny.kachi.ai.domain.llm

/**
 * 모델 후보 하나를 불러 실패한 기록.
 *
 * @property model 제공자와 모델을 함께 적은 이름
 * @property httpStatus 응답의 HTTP 상태(실패 기록에 상태가 없으면 null)
 * @property responseExcerpt 실패한 응답의 앞부분(응답을 받지 못했으면 null)
 */
data class LlmAttempt(
    val model: String,
    val failureCode: LlmFailureCode,
    val httpStatus: Int?,
    val responseExcerpt: String?
) {

    /** [responseExcerpt]의 내용을 뺀 문자열. */
    override fun toString(): String = "LlmAttempt(model=$model, failureCode=$failureCode, httpStatus=$httpStatus)"

    companion object {

        /**
         * 실제 호출이 낸 실패를 기록으로 옮기는 함수.
         */
        fun of(failure: LlmFailure): LlmAttempt {
            val model = requireNotNull(failure.model) { "모델을 부르지 않은 실패는 시도로 남길 수 없습니다: ${failure.code}" }

            return LlmAttempt(
                model = model.qualifiedCode,
                failureCode = failure.code,
                httpStatus = failure.statusCode,
                responseExcerpt = failure.responseExcerpt
            )
        }
    }
}
