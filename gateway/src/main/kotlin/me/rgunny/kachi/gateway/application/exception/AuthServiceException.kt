package me.rgunny.kachi.gateway.application.exception

/**
 * 인증 API의 연결 실패, 제한 시간 초과, 서비스 토큰 오류, 해석할 수 없는 응답.
 *
 * [cause]의 메시지에는 user-service의 응답 본문이 들어갈 수 있다.
 */
class AuthServiceException(
    cause: Throwable? = null
) : GatewayException(LoginErrorCode.AUTH_SERVICE_CALL_FAILED, cause)
