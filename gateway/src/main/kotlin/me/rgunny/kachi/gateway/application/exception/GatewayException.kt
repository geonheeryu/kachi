package me.rgunny.kachi.gateway.application.exception

/**
 * gateway application 예외의 뿌리.
 */
abstract class GatewayException(
    val errorCode: GatewayErrorCode,
    cause: Throwable? = null
) : RuntimeException(errorCode.message, cause)
