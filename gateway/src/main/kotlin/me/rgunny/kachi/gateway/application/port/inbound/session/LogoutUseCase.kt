package me.rgunny.kachi.gateway.application.port.inbound.session

import me.rgunny.kachi.gateway.application.port.outbound.auth.model.LoginTokens

/**
 * 끝난 세션의 토큰을 다시 쓰지 못하게 하는 입력 포트.
 */
interface LogoutUseCase {

    /**
     * 세션의 refresh token을 폐기하는 함수.
     *
     * 폐기하지 못해도 예외를 던지지 않아, 호출자는 항상 세션을 지울 수 있다.
     */
    fun logout(tokens: LoginTokens)
}
