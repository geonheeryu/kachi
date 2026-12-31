package me.rgunny.kachi.gateway.application.exception

/**
 * 로그인 코드가 끝났거나, 난수가 다르거나, 그 사용자가 탈퇴해 로그인할 수 없음.
 */
class LoginRejectedException : GatewayException(LoginErrorCode.LOGIN_REJECTED)
