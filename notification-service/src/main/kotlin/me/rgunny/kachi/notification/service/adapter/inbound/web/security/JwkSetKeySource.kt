package me.rgunny.kachi.notification.service.adapter.inbound.web.security

import com.nimbusds.jose.jwk.JWK
import com.nimbusds.jose.jwk.JWKMatcher
import com.nimbusds.jose.jwk.JWKSelector
import com.nimbusds.jose.jwk.source.JWKSetCacheRefreshEvaluator
import com.nimbusds.jose.jwk.source.JWKSetSource
import com.nimbusds.jose.proc.SecurityContext
import com.nimbusds.jwt.SignedJWT
import java.time.Clock
import reactor.core.publisher.Flux
import reactor.core.publisher.Mono
import reactor.core.scheduler.Schedulers

/**
 * 토큰의 서명을 확인할 공개 키를 찾는 class.
 */
class JwkSetKeySource(
    private val source: JWKSetSource<SecurityContext>,
    private val clock: Clock
) {

    /** 토큰이 가리키는 공개 키를 찾고, 없으면 공개 키를 다시 받아 찾는 함수. */
    fun keysFor(token: SignedJWT): Flux<JWK> {
        return Mono.fromCallable { find(JWKSelector(JWKMatcher.forJWSHeader(token.header))) }
            .subscribeOn(Schedulers.boundedElastic())
            .flatMapIterable { it }
    }

    private fun find(selector: JWKSelector): List<JWK> {
        val cached = source.getJWKSet(JWKSetCacheRefreshEvaluator.noRefresh(), clock.millis(), null)

        return selector.select(cached).ifEmpty {
            selector.select(source.getJWKSet(JWKSetCacheRefreshEvaluator.referenceComparison(cached), clock.millis(), null))
        }
    }
}
