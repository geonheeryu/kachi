package me.rgunny.kachi.notification.service.adapter.inbound.web.security

import org.springframework.security.core.Authentication
import org.springframework.security.oauth2.server.resource.InvalidBearerTokenException
import org.springframework.security.oauth2.server.resource.authentication.BearerTokenAuthenticationToken
import org.springframework.security.oauth2.server.resource.web.server.authentication.ServerBearerTokenAuthenticationConverter
import org.springframework.security.web.server.authentication.ServerAuthenticationConverter
import org.springframework.web.server.ServerWebExchange
import reactor.core.publisher.Mono

/**
 * 요청의 Bearer 토큰에서 서명한 JWT의 모양인 것만 넘기는 converter.
 *
 * Spring Security의 decoder는 암호화한 JWT의 모양에 401이 아닌 500으로 끝난다.
 */
class SignedTokenConverter : ServerAuthenticationConverter {
    private val bearerTokenConverter = ServerBearerTokenAuthenticationConverter()

    override fun convert(exchange: ServerWebExchange): Mono<Authentication> {
        return bearerTokenConverter.convert(exchange).flatMap { authentication ->
            if (isSigned((authentication as BearerTokenAuthenticationToken).token)) {
                Mono.just(authentication)
            } else {
                Mono.error(InvalidBearerTokenException("not a signed JWT"))
            }
        }
    }

    private fun isSigned(token: String): Boolean = token.count { it == '.' } == SIGNED_TOKEN_SEPARATORS

    private companion object {
        const val SIGNED_TOKEN_SEPARATORS = 2
    }
}
