package me.rgunny.kachi.notification.routing.exception.routing

/**
 * 수신자 조회 실패.
 */
class RecipientReaderException(
    errorCode: RoutingErrorCode,
    detail: String,
    cause: Throwable? = null,
) : RoutingException(
    errorCode = errorCode,
    message = "${errorCode.message} ($detail)",
    cause = cause,
)
