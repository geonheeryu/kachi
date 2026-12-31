package me.rgunny.kachi.notification.routing.application.service

/**
 * 요약의 구독 수신자를 다음에 읽을 위치.
 *
 * [batch]는 키워드 묶음의 번호(0부터)이고, [pageCursor]가 null이면 그 묶음의 첫 페이지다.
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
     *
     * 묶음의 첫 페이지면 콜론 뒤가 비어 있다.
     */
    fun encode(): String = "$batch$SEPARATOR${pageCursor.orEmpty()}"

    companion object {
        private const val SEPARATOR = ':'

        val FIRST = SubscriberCursor(batch = 0, pageCursor = null)

        /**
         * [encode]의 결과를 되돌리는 함수.
         *
         * 페이지 커서에는 콜론이 들어 있을 수 있다.
         */
        fun decode(value: String): SubscriberCursor {
            val batch = value.substringBefore(SEPARATOR, missingDelimiterValue = "").toIntOrNull()
            requireNotNull(batch) { "invalid subscriber cursor. cursor=$value" }

            return SubscriberCursor(batch = batch, pageCursor = value.substringAfter(SEPARATOR).ifEmpty { null })
        }
    }
}
