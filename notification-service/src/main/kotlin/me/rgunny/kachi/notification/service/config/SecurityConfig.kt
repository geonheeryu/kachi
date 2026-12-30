package me.rgunny.kachi.notification.service.config

import io.netty.channel.ChannelOption
import me.rgunny.kachi.notification.service.adapter.inbound.web.ApiPaths
import me.rgunny.kachi.notification.service.adapter.inbound.web.security.ServiceTokenAuthenticationFilter
import me.rgunny.kachi.notification.service.adapter.inbound.web.security.ServiceTokenEntryPoint
import me.rgunny.kachi.notification.service.adapter.inbound.web.security.ServiceTokenVerifier
import me.rgunny.kachi.notification.service.adapter.inbound.web.security.SignedTokenConverter
import me.rgunny.kachi.notification.service.adapter.inbound.web.security.UnauthenticatedEntryPoint
import org.springframework.boot.context.properties.EnableConfigurationProperties
import org.springframework.boot.security.oauth2.server.resource.autoconfigure.reactive.JwkSetUriReactiveJwtDecoderBuilderCustomizer
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import org.springframework.core.Ordered
import org.springframework.core.annotation.Order
import org.springframework.http.HttpMethod
import org.springframework.http.client.reactive.ReactorClientHttpConnector
import org.springframework.security.config.web.server.SecurityWebFiltersOrder
import org.springframework.security.config.web.server.ServerHttpSecurity
import org.springframework.security.oauth2.core.OAuth2TokenValidator
import org.springframework.security.oauth2.jwt.Jwt
import org.springframework.security.oauth2.jwt.JwtClaimValidator
import org.springframework.security.web.server.SecurityWebFilterChain
import org.springframework.security.web.server.util.matcher.ServerWebExchangeMatchers
import org.springframework.web.reactive.function.client.WebClient
import reactor.netty.http.client.HttpClient

/**
 * HTTP API의 인증 설정.
 *
 * 받아 둔 공개 키는 모르는 키로 서명한 토큰이 올 때까지 쓰므로, 토큰을 서명하는 개인 키가 새면 이 서비스를 다시 띄워야 한다.
 */
@Configuration
@EnableConfigurationProperties(JwkSetProperties::class, ServiceTokenHashProperties::class)
class SecurityConfig {

    /** 알림 접수 API를 서비스 토큰으로만 여는 filter chain을 만드는 함수. */
    @Bean
    @Order(Ordered.HIGHEST_PRECEDENCE)
    fun notificationRequestSecurityWebFilterChain(
        http: ServerHttpSecurity,
        hashes: ServiceTokenHashProperties,
        serviceTokenEntryPoint: ServiceTokenEntryPoint
    ): SecurityWebFilterChain {
        val serviceTokenFilter = ServiceTokenAuthenticationFilter(ServiceTokenVerifier(hashes.notificationRequest))

        return http
            .securityMatcher(ServerWebExchangeMatchers.pathMatchers(HttpMethod.POST, ApiPaths.V1_NOTIFICATIONS))
            // 쿠키를 쓰지 않는 API
            .csrf { it.disable() }
            .formLogin { it.disable() }
            .httpBasic { it.disable() }
            .logout { it.disable() }
            .addFilterAt(serviceTokenFilter, SecurityWebFiltersOrder.AUTHENTICATION)
            .authorizeExchange { it.anyExchange().authenticated() }
            .exceptionHandling { it.authenticationEntryPoint(serviceTokenEntryPoint) }
            .build()
    }

    /** 받은 알림 API는 사용자의, 운영 API는 관리자의 access token으로만 여는 filter chain을 만드는 함수. */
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
                    .pathMatchers(ApiPaths.V1_ADMIN_ANY).hasRole(ADMIN_ROLE)
                    .anyExchange().denyAll()
            }
            .exceptionHandling { it.authenticationEntryPoint(unauthenticatedEntryPoint) }
            .oauth2ResourceServer {
                it.bearerTokenConverter(SignedTokenConverter()).authenticationEntryPoint(unauthenticatedEntryPoint).jwt { }
            }
            .build()
    }

    /** 종류가 access token인 토큰만 통과시키는 validator를 만드는 함수. */
    @Bean
    fun accessTokenTypeValidator(): OAuth2TokenValidator<Jwt> {
        return JwtClaimValidator<String>(TYPE_CLAIM) { it == ACCESS_TYPE }
    }

    /** 공개 키를 받는 요청에 제한 시간을 거는 customizer를 만드는 함수. */
    @Bean
    fun jwkSetTimeoutCustomizer(properties: JwkSetProperties): JwkSetUriReactiveJwtDecoderBuilderCustomizer {
        val httpClient = HttpClient.create()
            .option(ChannelOption.CONNECT_TIMEOUT_MILLIS, properties.timeout.toMillis().toInt())
            .responseTimeout(properties.timeout)
        val webClient = WebClient.builder().clientConnector(ReactorClientHttpConnector(httpClient)).build()

        return JwkSetUriReactiveJwtDecoderBuilderCustomizer { it.webClient(webClient) }
    }

    private companion object {
        const val USER_ROLE = "USER"
        const val ADMIN_ROLE = "ADMIN"
        const val TYPE_CLAIM = "type"
        const val ACCESS_TYPE = "ACCESS"
    }
}
