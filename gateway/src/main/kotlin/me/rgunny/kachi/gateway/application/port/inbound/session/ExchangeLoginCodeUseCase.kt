package me.rgunny.kachi.gateway.application.port.inbound.session

import me.rgunny.kachi.gateway.domain.UserLogin

/**
 * 로그인 코드로 로그인을 시작하는 입력 포트.
 */
interface ExchangeLoginCodeUseCase {

    /**
     * [code]와 로그인한 브라우저의 난수로 토큰을 받아 로그인을 만드는 함수.
     *
     * 거절되면 [me.rgunny.kachi.gateway.application.exception.LoginRejectedException],
     * 답을 받지 못하면 [me.rgunny.kachi.gateway.application.exception.AuthServiceException]을 던진다.
     */
    fun exchange(code: String, browserKey: String): UserLogin
}
