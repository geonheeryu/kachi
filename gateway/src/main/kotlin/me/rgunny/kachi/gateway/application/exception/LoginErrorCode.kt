package me.rgunny.kachi.gateway.application.exception

/**
 * 로그인 세션의 에러 코드.
 */
enum class LoginErrorCode(
    override val code: String,
    override val message: String
) : GatewayErrorCode {
    LOGIN_REJECTED(
        code = "LOGIN_REJECTED",
        message = "user-service가 로그인 코드를 거절했습니다"
    ),
    AUTH_SERVICE_CALL_FAILED(
        code = "AUTH_SERVICE_CALL_FAILED",
        message = "user-service의 인증 API 호출에 실패했습니다"
    )
}
