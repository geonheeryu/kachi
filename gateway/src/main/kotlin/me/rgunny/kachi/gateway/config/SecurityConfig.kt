package me.rgunny.kachi.gateway.config

import me.rgunny.kachi.gateway.adapter.inbound.web.security.CsrfDeniedHandler
import me.rgunny.kachi.gateway.adapter.inbound.web.security.EndLoginSessionLogoutHandler
import me.rgunny.kachi.gateway.adapter.inbound.web.session.SessionCsrfTokenRepository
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
 */
@Configuration
class SecurityConfig(
    private val csrfDeniedHandler: CsrfDeniedHandler,
    private val endLoginSessionLogoutHandler: EndLoginSessionLogoutHandler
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
                addLogoutHandler(endLoginSessionLogoutHandler)
                logoutSuccessHandler = HttpStatusReturningLogoutSuccessHandler(HttpStatus.NO_CONTENT)
            }
            exceptionHandling { accessDeniedHandler = csrfDeniedHandler }
        }

        return http.build()
    }
}
