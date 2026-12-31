package me.rgunny.kachi.gateway.application.port.outbound.session

import me.rgunny.kachi.gateway.domain.LoginTokens

/**
 * 세션에 보관한 토큰을 읽고 바꾸는 출력 포트.
 *
 * 함수마다 저장소의 지금 값을 다른 요청이 끼어들지 못하게 읽고 쓴다.
 */
interface LoginSessionPort {

    fun find(sessionId: String): LoginTokens?

    /** 세션의 토큰을 바꾸고 그 결과를 답하는 함수(그사이 지워진 세션은 false). */
    fun replace(sessionId: String, tokens: LoginTokens): Boolean

    /** 세션을 지우고 거기 있던 토큰을 돌려주는 함수(이미 지워진 세션은 null). */
    fun remove(sessionId: String): LoginTokens?
}
