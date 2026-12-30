package me.rgunny.kachi.notification.service.adapter.inbound.web.security

import org.springframework.security.core.authority.AuthorityUtils
import org.springframework.security.core.context.ReactiveSecurityContextHolder
import org.springframework.security.web.authentication.preauth.PreAuthenticatedAuthenticationToken
import org.springframework.web.server.ServerWebExchange
import org.springframework.web.server.WebFilter
import org.springframework.web.server.WebFilterChain
import reactor.core.publisher.Mono

/** 맞는 서비스 토큰을 보낸 요청을 인증된 요청으로 바꾸는 필터. */
class ServiceTokenAuthenticationFilter(
    private val verifier: ServiceTokenVerifier
) : WebFilter {

    override fun filter(exchange: ServerWebExchange, chain: WebFilterChain): Mono<Void> {
        val token = exchange.request.headers.getFirst(HEADER)
        if (token == null || !verifier.matches(token)) return chain.filter(exchange)

        return chain.filter(exchange).contextWrite(ReactiveSecurityContextHolder.withAuthentication(CALLER))
    }

    companion object {
        const val HEADER = "X-Internal-Token"
        private val CALLER =
            PreAuthenticatedAuthenticationToken("notification-request", null, AuthorityUtils.NO_AUTHORITIES)
    }
}
