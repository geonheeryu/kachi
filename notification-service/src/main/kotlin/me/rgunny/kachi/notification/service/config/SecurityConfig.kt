package me.rgunny.kachi.notification.service.config

import io.netty.channel.ChannelOption
import java.time.Clock
import me.rgunny.kachi.notification.service.adapter.inbound.web.ApiPaths
import me.rgunny.kachi.notification.service.adapter.inbound.web.security.UnauthenticatedEntryPoint
import org.springframework.boot.context.properties.EnableConfigurationProperties
import org.springframework.boot.security.oauth2.server.resource.autoconfigure.OAuth2ResourceServerProperties
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import org.springframework.http.HttpMethod
import org.springframework.http.client.reactive.ReactorClientHttpConnector
import org.springframework.security.config.web.server.ServerHttpSecurity
import org.springframework.security.oauth2.core.OAuth2TokenValidator
import org.springframework.security.oauth2.jwt.BadJwtException
import org.springframework.security.oauth2.jwt.Jwt
import org.springframework.security.oauth2.jwt.JwtClaimNames
import org.springframework.security.oauth2.jwt.JwtClaimValidator
import org.springframework.security.oauth2.jwt.JwtIssuerValidator
import org.springframework.security.oauth2.jwt.JwtTimestampValidator
import org.springframework.security.oauth2.jwt.JwtValidators
import org.springframework.security.oauth2.jwt.NimbusReactiveJwtDecoder
import org.springframework.security.oauth2.jwt.ReactiveJwtDecoder
import org.springframework.security.web.server.SecurityWebFilterChain
import org.springframework.web.reactive.function.client.WebClient
import reactor.core.publisher.Mono
import reactor.netty.http.client.HttpClient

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

    /**
     * user-service가 발급한 사용자의 access token만 통과시키는 decoder를 만드는 함수.
     *
     * 받아 둔 공개 키는 모르는 키로 서명한 토큰이 올 때까지 쓰므로, 개인 키가 새면 이 서비스를 다시 띄워야 한다.
     */
    @Bean
    fun accessTokenDecoder(
        jwkSetProperties: JwkSetProperties,
        resourceServerProperties: OAuth2ResourceServerProperties,
        clock: Clock
    ): ReactiveJwtDecoder {
        val jwt = resourceServerProperties.jwt
        val httpClient = HttpClient.create()
            .option(ChannelOption.CONNECT_TIMEOUT_MILLIS, jwkSetProperties.timeout.toMillis().toInt())
            .responseTimeout(jwkSetProperties.timeout)
        val webClient = WebClient.builder().clientConnector(ReactorClientHttpConnector(httpClient)).build()
        val validators = listOf<OAuth2TokenValidator<Jwt>>(
            JwtTimestampValidator().apply { setClock(clock) },
            JwtIssuerValidator(jwt.issuerUri!!),
            JwtClaimValidator<Collection<String>>(JwtClaimNames.AUD) { it?.any(jwt.audiences::contains) == true },
            JwtClaimValidator<String>(TYPE_CLAIM) { it == ACCESS_TYPE }
        )

        val decoder = NimbusReactiveJwtDecoder.withJwkSetUri(jwt.jwkSetUri!!).webClient(webClient).build().apply {
            setJwtValidator(JwtValidators.createDefaultWithValidators(validators))
        }

        return ReactiveJwtDecoder { token ->
            // 암호화한 토큰(다섯 조각)이면 Nimbus decoder가 401이 아닌 500으로 끝남
            if (token.count { it == '.' } == SIGNED_TOKEN_SEPARATORS) decoder.decode(token) else Mono.error(BadJwtException("not a signed JWT"))
        }
    }

    private companion object {
        const val USER_ROLE = "USER"
        const val TYPE_CLAIM = "type"
        const val ACCESS_TYPE = "ACCESS"
        const val SIGNED_TOKEN_SEPARATORS = 2
    }
}
