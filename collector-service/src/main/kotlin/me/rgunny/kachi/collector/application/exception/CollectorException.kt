package me.rgunny.kachi.collector.application.exception

/**
 * collector-service application 예외의 최상위 타입.
 *
 * application 계층에서 던지는 예외는 모두 이 타입을 상속해 [errorCode]를 갖는다.
 * 예외를 다루는 지점(수집 실행 기록, 운영 API 오류 응답)이 단일 규약으로 관리하기 위함이다.
 */
abstract class CollectorException(
    val errorCode: CollectorErrorCode,
    message: String = errorCode.message,
    cause: Throwable? = null
) : RuntimeException(message, cause) {

    companion object {

        /**
         * 에러 코드와 선택적 상세를 외부 노출 메시지 포맷으로 조립한다.
         *
         * 상세는 status나 응답 body처럼 호출 시점에만 알 수 있는 값이라 코드에 담을 수 없다.
         */
        fun messageOf(errorCode: CollectorErrorCode, detail: String?): String {
            return detail
                ?.takeIf { it.isNotBlank() }
                ?.let { "${errorCode.code} ${errorCode.message}: $it" }
                ?: "${errorCode.code} ${errorCode.message}"
        }
    }
}
