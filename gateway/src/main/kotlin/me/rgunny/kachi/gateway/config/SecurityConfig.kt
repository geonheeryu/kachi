package me.rgunny.kachi.gateway.config

import me.rgunny.kachi.gateway.adapter.inbound.web.security.CsrfDeniedHandler
import me.rgunny.kachi.gateway.adapter.inbound.web.security.RevokeTokenLogoutHandler
import me.rgunny.kachi.gateway.adapter.inbound.web.security.SessionCsrfTokenRepository
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import org.springframework.http.HttpStatus
import org.springframework.security.config.annotation.web.builders.HttpSecurity
import org.springframework.security.config.annotation.web.invoke
import org.springframework.security.config.http.SessionCreationPolicy
import org.springframework.security.web.SecurityFilterChain
import org.springframework.security.web.authentication.logout.HttpStatusReturningLogoutSuccessHandler

/**
 * 브라우저의 쓰기 요청에 CSRF token을 요구하고 로그아웃을 받는 설정.
 *
 * 로그인이 필요한 경로는 [UserServiceRouteConfig]의 필터가 정한다.
 */
@Configuration
class SecurityConfig(
    private val csrfDeniedHandler: CsrfDeniedHandler,
    private val revokeTokenLogoutHandler: RevokeTokenLogoutHandler
) {

    @Bean
    fun securityFilterChain(http: HttpSecurity): SecurityFilterChain {
        http {
            authorizeHttpRequests { authorize(anyRequest, permitAll) }
            // 로그인 세션은 callback만 만들고 Spring Security는 세션에 저장하지 않음
            sessionManagement { sessionCreationPolicy = SessionCreationPolicy.STATELESS }
            csrf { csrfTokenRepository = SessionCsrfTokenRepository() }
            logout {
                logoutUrl = "/logout"
                addLogoutHandler(revokeTokenLogoutHandler)
                logoutSuccessHandler = HttpStatusReturningLogoutSuccessHandler(HttpStatus.NO_CONTENT)
            }
            exceptionHandling { accessDeniedHandler = csrfDeniedHandler }
        }

        return http.build()
    }
}
