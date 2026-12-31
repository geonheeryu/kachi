package me.rgunny.kachi.gateway.application.port.inbound.session

/**
 * 로그인 세션을 끝내는 입력 포트.
 */
interface LogoutUseCase {

    /**
     * 세션을 지우고 그 세션의 refresh token을 폐기하는 함수.
     *
     * 토큰을 폐기하지 못해도 예외를 던지지 않는다.
     */
    fun logout(sessionId: String)
}
