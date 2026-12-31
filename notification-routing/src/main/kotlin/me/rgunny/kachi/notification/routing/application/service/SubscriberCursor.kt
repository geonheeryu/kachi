package me.rgunny.kachi.notification.routing.application.service

/**
 * 요약의 구독 수신자를 다음에 읽을 위치([pageCursor]가 null이면 키워드 묶음 [batch]의 첫 페이지).
 */
internal data class SubscriberCursor(
    val batch: Int,
    val pageCursor: String?,
) {
    init {
        require(batch >= 0) { "batch must not be negative. batch=$batch" }
        require(pageCursor == null || pageCursor.isNotBlank()) { "pageCursor must not be blank" }
    }

    /**
     * `{묶음 번호}:{페이지 커서}`로 바꾸는 함수.
     */
    fun encode(): String = "$batch$SEPARATOR${pageCursor.orEmpty()}"

    companion object {
        private const val SEPARATOR = ':'

        val FIRST = SubscriberCursor(batch = 0, pageCursor = null)

        /**
         * 페이지 커서에 콜론이 있어도 [encode]의 결과를 되돌리는 함수.
         */
        fun decode(value: String): SubscriberCursor {
            val batch = value.substringBefore(SEPARATOR, missingDelimiterValue = "").toIntOrNull()
            requireNotNull(batch) { "invalid subscriber cursor. cursor=$value" }

            return SubscriberCursor(batch = batch, pageCursor = value.substringAfter(SEPARATOR).ifEmpty { null })
        }
    }
}
