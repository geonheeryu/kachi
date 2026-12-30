package me.rgunny.kachi.gateway.adapter.inbound.web.login

import jakarta.servlet.http.HttpServletRequest
import me.rgunny.kachi.gateway.adapter.session.LoginTokensCodec
import me.rgunny.kachi.gateway.domain.LoginTokens

/**
 * 브라우저의 요청에 붙은 로그인 세션.
 */
object LoginSession {

    /**
     * 토큰을 담은 새 세션을 만드는 함수.
     *
     * 로그인하기 전의 세션을 이어 쓰면 그 식별자를 심은 공격자도 로그인된다.
     */
    fun start(request: HttpServletRequest, tokens: LoginTokens) {
        request.getSession(false)?.invalidate()
        request.getSession(true).setAttribute(LoginTokensCodec.ATTRIBUTE, LoginTokensCodec.encode(tokens))
    }

    /** 세션에 보관한 토큰을 읽는 함수(로그인하지 않은 요청은 null). */
    fun tokens(request: HttpServletRequest): LoginTokens? {
        return (request.getSession(false)?.getAttribute(LoginTokensCodec.ATTRIBUTE) as? String)?.let(LoginTokensCodec::decode)
    }

    fun exists(request: HttpServletRequest): Boolean = tokens(request) != null
}
