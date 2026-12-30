package me.rgunny.kachi.gateway.application.port.inbound.session

import me.rgunny.kachi.gateway.domain.LoginTokens

/**
 * 로그아웃한 세션의 토큰을 다시 쓰지 못하게 하는 입력 포트.
 */
interface LogoutUseCase {

    fun logout(tokens: LoginTokens)
}
