package me.rgunny.kachi.user.config

import jakarta.servlet.DispatcherType
import me.rgunny.kachi.user.adapter.inbound.web.ApiPaths
import me.rgunny.kachi.user.adapter.inbound.web.oauth.CustomOAuth2UserService
import me.rgunny.kachi.user.adapter.inbound.web.oauth.OAuth2AuthenticationFailureHandler
import me.rgunny.kachi.user.adapter.inbound.web.oauth.OAuth2AuthenticationSuccessHandler
import me.rgunny.kachi.user.adapter.inbound.web.security.JwtAuthenticationFilter
import me.rgunny.kachi.user.adapter.inbound.web.security.ServiceCaller
import me.rgunny.kachi.user.adapter.inbound.web.security.ServiceTokenAuthenticationFilter
import me.rgunny.kachi.user.adapter.inbound.web.security.ServiceTokenCallers
import me.rgunny.kachi.user.adapter.inbound.web.security.ServiceTokenRejectionHandler
import me.rgunny.kachi.user.adapter.inbound.web.security.UnauthenticatedEntryPoint
import me.rgunny.kachi.user.application.port.inbound.auth.AuthenticateAccessTokenUseCase
import me.rgunny.kachi.user.application.token.TokenRole
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import org.springframework.core.Ordered
import org.springframework.core.annotation.Order
import org.springframework.http.HttpMethod
import org.springframework.security.config.annotation.web.builders.HttpSecurity
import org.springframework.security.config.http.SessionCreationPolicy
import org.springframework.security.oauth2.client.web.AuthorizationRequestRepository
import org.springframework.security.oauth2.core.endpoint.OAuth2AuthorizationRequest
import org.springframework.security.web.SecurityFilterChain
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter

@Configuration
class SecurityConfig {

    /**
     * internal API를 서비스 토큰으로만 여는 filter chain을 만드는 함수.
     */
    @Bean
    @Order(Ordered.HIGHEST_PRECEDENCE)
    fun internalSecurityFilterChain(
        http: HttpSecurity,
        serviceTokenCallers: ServiceTokenCallers,
        serviceTokenRejectionHandler: ServiceTokenRejectionHandler
    ): SecurityFilterChain {
        http
            .securityMatcher(ApiPaths.ALL_VERSIONS_INTERNAL_ANY)
            .csrf { it.disable() }
            .sessionManagement { it.sessionCreationPolicy(SessionCreationPolicy.STATELESS) }
            .formLogin { it.disable() }
            .httpBasic { it.disable() }
            .exceptionHandling { exceptions ->
                exceptions
                    .authenticationEntryPoint(serviceTokenRejectionHandler)
                    .accessDeniedHandler(serviceTokenRejectionHandler)
            }
            .authorizeHttpRequests { requests ->
                requests
                    .requestMatchers(HttpMethod.GET, ApiPaths.V1_INTERNAL_ACTIVE_KEYWORDS)
                    .hasAnyAuthority(ServiceCaller.COLLECTOR.authority, ServiceCaller.AI.authority)
                    .requestMatchers(HttpMethod.POST, ApiPaths.V1_INTERNAL_SUBSCRIPTION_RECIPIENTS_SEARCH)
                    .hasAuthority(ServiceCaller.ROUTING.authority)
                    .requestMatchers(HttpMethod.GET, ApiPaths.V1_INTERNAL_USERS)
                    .hasAuthority(ServiceCaller.ROUTING.authority)
                    .requestMatchers(HttpMethod.GET, ApiPaths.V1_INTERNAL_CHANNEL_BINDING)
                    .hasAuthority(ServiceCaller.WORKER.authority)
                    .requestMatchers(HttpMethod.POST, ApiPaths.V1_INTERNAL_TELEGRAM_LINK)
                    .hasAuthority(ServiceCaller.TELEGRAM_BINDING.authority)
                    .requestMatchers(HttpMethod.POST, ApiPaths.V1_INTERNAL_LOGIN_CODE_EXCHANGE)
                    .hasAuthority(ServiceCaller.GATEWAY.authority)
                    .requestMatchers(HttpMethod.POST, ApiPaths.V1_INTERNAL_TOKEN_REFRESH)
                    .hasAuthority(ServiceCaller.GATEWAY.authority)
                    .requestMatchers(HttpMethod.POST, ApiPaths.V1_INTERNAL_LOGOUT)
                    .hasAuthority(ServiceCaller.GATEWAY.authority)
                    .requestMatchers(HttpMethod.POST, ApiPaths.V1_INTERNAL_ADMIN_LOGIN)
                    .hasAuthority(ServiceCaller.GATEWAY.authority)
                    .requestMatchers(HttpMethod.POST, ApiPaths.V1_INTERNAL_ADMIN_TOKEN_REFRESH)
                    .hasAuthority(ServiceCaller.GATEWAY.authority)
                    .requestMatchers(HttpMethod.POST, ApiPaths.V1_INTERNAL_ADMIN_LOGOUT)
                    .hasAuthority(ServiceCaller.GATEWAY.authority)
                    .anyRequest().denyAll()
            }
            .addFilterBefore(
                ServiceTokenAuthenticationFilter(serviceTokenCallers),
                UsernamePasswordAuthenticationFilter::class.java
            )

        return http.build()
    }

    @Bean
    fun securityFilterChain(
        http: HttpSecurity,
        authenticateAccessTokenUseCase: AuthenticateAccessTokenUseCase,
        unauthenticatedEntryPoint: UnauthenticatedEntryPoint,
        customOAuth2UserService: CustomOAuth2UserService,
        oAuth2AuthenticationSuccessHandler: OAuth2AuthenticationSuccessHandler,
        oAuth2AuthenticationFailureHandler: OAuth2AuthenticationFailureHandler,
        oAuth2AuthorizationRequestRepository: AuthorizationRequestRepository<OAuth2AuthorizationRequest>
    ): SecurityFilterChain {
        http
            // JWT 기반 stateless API로 갈 예정이므로 서버 세션과 CSRF 토큰을 사용하지 않는다.
            .csrf { it.disable() }
            .sessionManagement { it.sessionCreationPolicy(SessionCreationPolicy.STATELESS) }
            // API 서버에서는 브라우저 기본 로그인 화면과 Basic 인증을 노출하지 않는다.
            .formLogin { it.disable() }
            .httpBasic { it.disable() }
            .exceptionHandling { exceptions ->
                // OAuth2 Login 기본 entry point가 API 미인증 요청을 redirect로 바꾸지 않게 한다.
                exceptions.authenticationEntryPoint(unauthenticatedEntryPoint)
            }
            .authorizeHttpRequests { requests ->
                requests
                    // 400, 404, 405, 500을 401로 덮지 않게 여는 오류 dispatch (토큰 필터를 다시 거치지 않음)
                    .dispatcherTypeMatchers(DispatcherType.ERROR).permitAll()
                    // Actuator 헬스체크 endpoint는 인증 없이 접근할 수 있게 한다.
                    .requestMatchers("/actuator/health", "/actuator/health/**").permitAll()
                    // 토큰 없는 Prometheus scrape 경로 (외부 공개를 배포 네트워크가 막는다는 전제, ADR 052)
                    .requestMatchers("/actuator/prometheus").permitAll()
                    // 토큰을 검증하는 서비스가 읽는 공개 키
                    .requestMatchers(HttpMethod.GET, ApiPaths.JWKS).permitAll()
                    // OAuth2 provider 이동과 callback endpoint는 Spring Security OAuth2 filter가 처리한다.
                    .requestMatchers("/oauth2/**", "/login/oauth2/**").permitAll()
                    // 일반 사용자만 부르는 내 정보 API (버전을 다르게 적은 /api/1/me 포함)
                    .requestMatchers(ApiPaths.ALL_VERSIONS_ME_ANY).hasRole(TokenRole.USER.name)
                    // 그 외 API는 access token 인증을 요구한다.
                    .anyRequest().authenticated()
            }
            .oauth2Login { oauth2 ->
                oauth2
                    .authorizationEndpoint { authorization ->
                        // stateless API 구조에 맞춰 OAuth2 authorization request를 세션 대신 쿠키에 저장한다.
                        authorization.authorizationRequestRepository(oAuth2AuthorizationRequestRepository)
                    }
                    .userInfoEndpoint { userInfo ->
                        // provider별 attributes를 내부 사용자 식별자로 변환한다.
                        userInfo.userService(customOAuth2UserService)
                    }
                    .successHandler(oAuth2AuthenticationSuccessHandler)
                    .failureHandler(oAuth2AuthenticationFailureHandler)
            }
            .addFilterBefore(
                // Bearer token을 SecurityContext 인증 정보로 변환한다.
                JwtAuthenticationFilter(authenticateAccessTokenUseCase),
                UsernamePasswordAuthenticationFilter::class.java
            )

        return http.build()
    }
}
