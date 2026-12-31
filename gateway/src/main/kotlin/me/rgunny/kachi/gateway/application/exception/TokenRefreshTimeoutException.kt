package me.rgunny.kachi.gateway.application.exception

/**
 * 같은 세션의 다른 요청이 시작한 재발급을 제한 시간 안에 받지 못함.
 */
class TokenRefreshTimeoutException : GatewayException(LoginErrorCode.TOKEN_REFRESH_TIMEOUT)
