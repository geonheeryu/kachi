package me.rgunny.kachi.ai.domain.llm

/**
 * LLM 호출 실패를 책임·지속 두 축과 함께 보존하는 값.
 */
data class LlmFailure(
    val code: LlmFailureCode,
    /** 실패를 낸 모델(후보를 하나도 부르지 못한 실패는 null). */
    val model: LlmModel?,
    val message: String = code.defaultMessage,
    val statusCode: Int? = null,
    val retryAfterMillis: Long? = null,
    /**
     * 실패한 응답의 앞부분(응답을 받지 못했으면 null).
     *
     * 기사 본문이 섞일 수 있어 로그, 지표, 이벤트에 실으면 안 된다.
     */
    val responseExcerpt: String? = null
) {
    init {
        require(message.isNotBlank()) { "LLM 실패 메시지는 빈 값일 수 없습니다" }
        require(retryAfterMillis == null || retryAfterMillis >= 0) { "Retry-After는 음수일 수 없습니다" }
        require(responseExcerpt == null || responseExcerpt.length <= MAX_RESPONSE_EXCERPT_LENGTH) {
            "LLM 응답 앞부분은 ${MAX_RESPONSE_EXCERPT_LENGTH}자를 넘을 수 없습니다"
        }
    }

    /** 실패를 낸 제공자(모델이 없으면 null). */
    val provider: LlmProvider?
        get() = model?.provider

    /** 로그와 메시지에 쓰는 제공자 code(모델이 정해지지 않은 실패면 [NO_PROVIDER]). */
    val providerCode: String
        get() = provider?.code ?: NO_PROVIDER

    val attribution: LlmFailureAttribution
        get() = code.attribution

    /** 다음 tick이나 다음 후보에서 저절로 풀리는가. */
    val transient: Boolean
        get() = code.transient

    /**
     * 실제로 provider를 호출해서 얻은 실패인가.
     */
    val fromActualCall: Boolean
        get() = attribution != LlmFailureAttribution.NONE

    /**
     * 서킷 브레이커에 실패로 기록할 것인가.
     */
    val recordsInCircuit: Boolean
        get() = fromActualCall && transient

    /** 이 모델을 한동안 후보에서 뺄 것인가. */
    val holdsModel: Boolean
        get() = attribution == LlmFailureAttribution.MODEL && !transient

    /** 이 제공자의 모든 모델을 한동안 후보에서 뺄 것인가. */
    val holdsProvider: Boolean
        get() = attribution == LlmFailureAttribution.PROVIDER && !transient

    /** [responseExcerpt]를 빼고 문자열로 바꾸는 함수. */
    override fun toString(): String {
        return "LlmFailure(code=$code, model=$model, message=$message, statusCode=$statusCode, retryAfterMillis=$retryAfterMillis)"
    }

    companion object {
        const val NO_PROVIDER = "none"

        /** [responseExcerpt]의 문자 수 상한. */
        const val MAX_RESPONSE_EXCERPT_LENGTH = 500

        /**
         * 응답에서 [responseExcerpt]로 남길 앞부분(응답이 비었으면 null)을 잘라 내는 함수.
         */
        fun excerptOf(response: String): String? = response.take(MAX_RESPONSE_EXCERPT_LENGTH).ifBlank { null }
    }
}
