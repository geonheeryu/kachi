package me.rgunny.kachi.notification.service.config

import com.nimbusds.jose.jwk.source.CachingJWKSetSource
import com.nimbusds.jose.jwk.source.JWKSetSource
import com.nimbusds.jose.jwk.source.URLBasedJWKSetSource
import com.nimbusds.jose.proc.SecurityContext
import com.nimbusds.jose.util.DefaultResourceRetriever
import java.net.URI
import java.net.URL
import java.time.Clock
import me.rgunny.kachi.notification.service.adapter.inbound.web.ApiPaths
import me.rgunny.kachi.notification.service.adapter.inbound.web.security.JwkSetKeySource
import me.rgunny.kachi.notification.service.adapter.inbound.web.security.UnauthenticatedEntryPoint
import org.springframework.boot.context.properties.EnableConfigurationProperties
import org.springframework.boot.security.oauth2.server.resource.autoconfigure.OAuth2ResourceServerProperties
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import org.springframework.http.HttpMethod
import org.springframework.security.config.web.server.ServerHttpSecurity
import org.springframework.security.oauth2.core.OAuth2TokenValidator
import org.springframework.security.oauth2.jwt.Jwt
import org.springframework.security.oauth2.jwt.JwtClaimNames
import org.springframework.security.oauth2.jwt.JwtClaimValidator
import org.springframework.security.oauth2.jwt.JwtIssuerValidator
import org.springframework.security.oauth2.jwt.JwtTimestampValidator
import org.springframework.security.oauth2.jwt.JwtValidators
import org.springframework.security.oauth2.jwt.NimbusReactiveJwtDecoder
import org.springframework.security.oauth2.jwt.ReactiveJwtDecoder
import org.springframework.security.web.server.SecurityWebFilterChain

/**
 * HTTP API의 인증 설정.
 */
@Configuration
@EnableConfigurationProperties(JwkSetProperties::class)
class SecurityConfig {

    /**
     * 받은 알림 API를 사용자의 access token으로만 여는 filter chain을 만드는 함수.
     *
     * 접수 API와 운영 API는 이 서비스에 접속할 수 있으면 누구나 부를 수 있다.
     */
    @Bean
    fun securityWebFilterChain(
        http: ServerHttpSecurity,
        unauthenticatedEntryPoint: UnauthenticatedEntryPoint
    ): SecurityWebFilterChain {
        return http
            // 쿠키를 쓰지 않는 API
            .csrf { it.disable() }
            .formLogin { it.disable() }
            .httpBasic { it.disable() }
            .logout { it.disable() }
            .authorizeExchange { exchanges ->
                exchanges
                    // 토큰 없는 상태 확인과 Prometheus scrape 경로 (외부 공개를 배포 네트워크가 막는다는 전제)
                    .pathMatchers(HttpMethod.GET, "/actuator/health", "/actuator/health/**", "/actuator/prometheus").permitAll()
                    .pathMatchers(HttpMethod.GET, ApiPaths.V1_ME_NOTIFICATIONS).hasRole(USER_ROLE)
                    .pathMatchers(HttpMethod.POST, ApiPaths.V1_NOTIFICATIONS).permitAll()
                    .pathMatchers(ApiPaths.V1_ADMIN_ANY).permitAll()
                    .anyExchange().denyAll()
            }
            .exceptionHandling { it.authenticationEntryPoint(unauthenticatedEntryPoint) }
            .oauth2ResourceServer { it.authenticationEntryPoint(unauthenticatedEntryPoint).jwt { } }
            .build()
    }

    /** user-service가 발급한 사용자의 access token만 통과시키는 decoder를 만드는 함수. */
    @Bean
    fun accessTokenDecoder(
        jwkSetProperties: JwkSetProperties,
        resourceServerProperties: OAuth2ResourceServerProperties,
        clock: Clock
    ): ReactiveJwtDecoder {
        val jwt = resourceServerProperties.jwt
        val keySource = JwkSetKeySource(jwkSetProperties.cachedSource(URI(jwt.jwkSetUri!!).toURL()), clock)
        val validators = listOf<OAuth2TokenValidator<Jwt>>(
            JwtTimestampValidator().apply { setClock(clock) },
            JwtIssuerValidator(jwt.issuerUri!!),
            JwtClaimValidator<Collection<String>>(JwtClaimNames.AUD) { it?.any(jwt.audiences::contains) == true },
            JwtClaimValidator<String>(TYPE_CLAIM) { it == ACCESS_TYPE }
        )

        return NimbusReactiveJwtDecoder.withJwkSource(keySource::keysFor).build().apply {
            setJwtValidator(JwtValidators.createDefaultWithValidators(validators))
        }
    }

    private fun JwkSetProperties.cachedSource(url: URL): JWKSetSource<SecurityContext> {
        val timeoutMillis = timeout.toMillis().toInt()
        val retriever = DefaultResourceRetriever(timeoutMillis, timeoutMillis, MAX_JWK_SET_BYTES)

        return CachingJWKSetSource(
            URLBasedJWKSetSource(url, retriever),
            cacheTtl.toMillis(),
            // 먼저 받기 시작한 요청이 연결과 응답을 모두 기다리는 시간
            timeout.multipliedBy(2).toMillis(),
            null
        )
    }

    private companion object {
        const val USER_ROLE = "USER"
        const val TYPE_CLAIM = "type"
        const val ACCESS_TYPE = "ACCESS"
        const val MAX_JWK_SET_BYTES = 51_200
    }
}
