package me.rgunny.kachi.gateway.application.exception

/**
 * gateway application 예외가 노출하는 에러 코드 규약.
 */
interface GatewayErrorCode {
    val code: String
    val message: String
}
