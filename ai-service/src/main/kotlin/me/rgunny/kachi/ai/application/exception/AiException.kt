package me.rgunny.kachi.ai.application.exception

/**
 * ai-service application 예외의 최상위 타입.
 */
abstract class AiException(
    val errorCode: AiErrorCode,
    message: String = errorCode.message,
    cause: Throwable? = null
) : RuntimeException(message, cause) {

    companion object {

        /**
         * 에러 코드와 선택적 상세를 외부 노출 메시지 포맷으로 조립하는 함수.
         */
        fun messageOf(errorCode: AiErrorCode, detail: String?): String {
            return detail
                ?.takeIf { it.isNotBlank() }
                ?.let { "${errorCode.code} ${errorCode.message}: $it" }
                ?: "${errorCode.code} ${errorCode.message}"
        }
    }
}
