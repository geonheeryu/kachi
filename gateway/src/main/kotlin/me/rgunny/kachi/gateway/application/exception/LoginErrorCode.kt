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
        message = "user-service가 로그인 코드나 refresh token을 거절했습니다"
    ),
    LOGIN_EXPIRED(
        code = "LOGIN_EXPIRED",
        message = "로그인이 끝났습니다"
    ),
    TOKEN_REFRESH_TIMEOUT(
        code = "TOKEN_REFRESH_TIMEOUT",
        message = "토큰 재발급이 제한 시간 안에 끝나지 않았습니다"
    ),
    AUTH_SERVICE_CALL_FAILED(
        code = "AUTH_SERVICE_CALL_FAILED",
        message = "user-service의 인증 API 호출에 실패했습니다"
    )
}
