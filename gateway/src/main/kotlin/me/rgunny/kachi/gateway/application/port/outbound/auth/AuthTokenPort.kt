package me.rgunny.kachi.gateway.application.port.outbound.auth

import me.rgunny.kachi.gateway.application.port.outbound.auth.model.LoginTokens

/**
 * user-service에서 토큰을 받고 폐기하는 출력 포트.
 *
 * 답을 받지 못하면 [me.rgunny.kachi.gateway.application.exception.AuthServiceException]을 던진다.
 */
interface AuthTokenPort {

    /**
     * 로그인 코드를 토큰으로 바꾸는 함수.
     *
     * 코드가 거절되면 [me.rgunny.kachi.gateway.application.exception.LoginRejectedException]을 던진다.
     */
    fun exchange(code: String, browserKey: String): LoginTokens

    fun revoke(refreshToken: String)
}
