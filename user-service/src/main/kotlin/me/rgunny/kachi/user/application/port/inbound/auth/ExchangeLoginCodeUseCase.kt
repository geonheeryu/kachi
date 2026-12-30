package me.rgunny.kachi.user.application.port.inbound.auth

import me.rgunny.kachi.user.application.port.inbound.auth.model.ExchangeLoginCodeCommand
import me.rgunny.kachi.user.application.port.inbound.auth.model.IssueAuthTokensResult

/**
 * 로그인 코드와 토큰의 교환.
 */
interface ExchangeLoginCodeUseCase {

    /**
     * 로그인 코드를 access token과 refresh token으로 바꾸는 함수.
     *
     * 교환에 실패해도 코드는 다시 쓸 수 없다.
     */
    fun exchange(command: ExchangeLoginCodeCommand): IssueAuthTokensResult
}
