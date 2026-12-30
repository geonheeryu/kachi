package me.rgunny.kachi.gateway.application.port.inbound.session

import me.rgunny.kachi.gateway.domain.LoginTokens

/**
 * 로그인 코드를 토큰으로 바꾸는 입력 포트.
 */
interface ExchangeLoginCodeUseCase {

    /**
     * [code]와 로그인한 브라우저의 난수로 토큰을 받는 함수.
     *
     * 코드가 끝났거나 난수가 다르면 [me.rgunny.kachi.gateway.application.exception.LoginRejectedException]을 던진다.
     */
    fun exchange(code: String, browserKey: String): LoginTokens
}
