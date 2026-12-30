package me.rgunny.kachi.user.config

import me.rgunny.kachi.user.adapter.inbound.web.oauth.CookieOAuth2AuthorizationRequestRepository
import me.rgunny.kachi.user.adapter.inbound.web.oauth.LoginResultUrl
import me.rgunny.kachi.user.adapter.inbound.web.oauth.OAuth2AuthenticationFailureHandler
import me.rgunny.kachi.user.adapter.inbound.web.oauth.OAuth2AuthenticationSuccessHandler
import me.rgunny.kachi.user.application.port.inbound.auth.IssueLoginCodeUseCase
import org.springframework.boot.context.properties.EnableConfigurationProperties
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import org.springframework.security.oauth2.client.web.AuthorizationRequestRepository
import org.springframework.security.oauth2.core.endpoint.OAuth2AuthorizationRequest

/**
 * OAuth2 브라우저 로그인의 성공·실패 처리와 stateless authorization request 저장소의 설정.
 */
@Configuration
@EnableConfigurationProperties(OAuth2Properties::class)
class OAuth2Config {

    @Bean
    fun loginResultUrl(oAuth2Properties: OAuth2Properties): LoginResultUrl {
        return LoginResultUrl(oAuth2Properties.gatewayUrl)
    }

    @Bean
    fun oAuth2AuthenticationSuccessHandler(
        issueLoginCodeUseCase: IssueLoginCodeUseCase,
        loginResultUrl: LoginResultUrl
    ): OAuth2AuthenticationSuccessHandler {
        return OAuth2AuthenticationSuccessHandler(issueLoginCodeUseCase, loginResultUrl)
    }

    @Bean
    fun oAuth2AuthenticationFailureHandler(loginResultUrl: LoginResultUrl): OAuth2AuthenticationFailureHandler {
        return OAuth2AuthenticationFailureHandler(loginResultUrl)
    }

    @Bean
    fun oAuth2AuthorizationRequestRepository(
        oAuth2Properties: OAuth2Properties
    ): AuthorizationRequestRepository<OAuth2AuthorizationRequest> {
        return CookieOAuth2AuthorizationRequestRepository(base64Secret = oAuth2Properties.cookieSecret)
    }
}
