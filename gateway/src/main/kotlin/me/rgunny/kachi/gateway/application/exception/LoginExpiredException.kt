package me.rgunny.kachi.gateway.application.exception

/**
 * 세션이 없거나, 로그인한 지 오래됐거나, refresh token을 더 쓸 수 없어 다시 로그인해야 하는 상태.
 */
class LoginExpiredException(
    cause: Throwable? = null
) : GatewayException(LoginErrorCode.LOGIN_EXPIRED, cause)
