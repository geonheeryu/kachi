package me.rgunny.kachi.gateway.application.port.outbound.session

import me.rgunny.kachi.gateway.domain.LoginTokens

/**
 * 세션에 보관한 토큰을 읽고 바꾸는 출력 포트.
 *
 * 다른 요청이 바꾼 값을 읽도록 부를 때마다 저장소에 접근한다.
 * 함수 하나가 저장소를 읽고 쓰는 사이에 다른 요청이 끼어들지 못한다.
 */
interface LoginSessionPort {

    fun find(sessionId: String): LoginTokens?

    /** 세션의 토큰을 바꾸고 그 결과를 답하는 함수(그사이 지워진 세션은 false). */
    fun replace(sessionId: String, tokens: LoginTokens): Boolean

    /** 세션을 지우고 거기 있던 토큰을 돌려주는 함수(이미 지워진 세션은 null). */
    fun remove(sessionId: String): LoginTokens?
}
