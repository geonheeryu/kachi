package me.rgunny.kachi.collector.application.exception

/**
 * collector-service application 예외의 최상위 타입.
 */
abstract class CollectorException(
    val errorCode: CollectorErrorCode,
    message: String = errorCode.message,
    cause: Throwable? = null
) : RuntimeException(message, cause) {

    companion object {

        /**
         * 에러 코드와 선택적 상세를 외부 노출 메시지로 조립하는 함수.
         */
        fun messageOf(errorCode: CollectorErrorCode, detail: String?): String {
            return detail
                ?.takeIf { it.isNotBlank() }
                ?.let { "${errorCode.code} ${errorCode.message}: $it" }
                ?: "${errorCode.code} ${errorCode.message}"
        }
    }
}
