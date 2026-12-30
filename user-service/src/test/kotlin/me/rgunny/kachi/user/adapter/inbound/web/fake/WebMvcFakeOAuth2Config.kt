package me.rgunny.kachi.user.adapter.inbound.web.fake

import me.rgunny.kachi.user.adapter.inbound.web.oauth.CookieOAuth2AuthorizationRequestRepository
import me.rgunny.kachi.user.adapter.inbound.web.oauth.CustomOAuth2UserService
import me.rgunny.kachi.user.adapter.inbound.web.oauth.LoginResultUrl
import me.rgunny.kachi.user.adapter.inbound.web.oauth.OAuth2AuthenticationFailureHandler
import me.rgunny.kachi.user.adapter.inbound.web.oauth.OAuth2AuthenticationSuccessHandler
import me.rgunny.kachi.user.adapter.inbound.web.oauth.OAuth2UserResolver
import me.rgunny.kachi.user.application.port.inbound.auth.model.ResolveOAuthUserCommand
import me.rgunny.kachi.user.application.port.inbound.auth.model.ResolveOAuthUserResult
import me.rgunny.kachi.user.application.port.inbound.auth.ResolveOAuthUserUseCase
import me.rgunny.kachi.user.domain.UserId
import org.springframework.boot.test.context.TestConfiguration
import org.springframework.context.annotation.Bean
import org.springframework.security.oauth2.client.registration.ClientRegistration
import org.springframework.security.oauth2.client.registration.ClientRegistrationRepository
import org.springframework.security.oauth2.client.registration.InMemoryClientRegistrationRepository
import org.springframework.security.oauth2.client.web.AuthorizationRequestRepository
import org.springframework.security.oauth2.core.AuthorizationGrantType
import org.springframework.security.oauth2.core.endpoint.OAuth2AuthorizationRequest
import java.net.URI

@TestConfiguration(proxyBeanMethods = false)
class WebMvcFakeOAuth2Config {

    @Bean
    fun customOAuth2UserService(): CustomOAuth2UserService {
        return CustomOAuth2UserService(OAuth2UserResolver(FakeResolveOAuthUserUseCase()))
    }

    @Bean
    fun oAuth2AuthenticationSuccessHandler(): OAuth2AuthenticationSuccessHandler {
        return OAuth2AuthenticationSuccessHandler(FakeIssueLoginCodeUseCase(), LOGIN_RESULT_URL)
    }

    @Bean
    fun oAuth2AuthenticationFailureHandler(): OAuth2AuthenticationFailureHandler {
        return OAuth2AuthenticationFailureHandler(LOGIN_RESULT_URL)
    }

    @Bean
    fun oAuth2AuthorizationRequestRepository(): AuthorizationRequestRepository<OAuth2AuthorizationRequest> {
        return CookieOAuth2AuthorizationRequestRepository("dGVzdC1jb29raWUtc2VjcmV0LXRlc3QtY29va2llLXNlY3JldA==")
    }

    @Bean
    fun clientRegistrationRepository(): ClientRegistrationRepository {
        return InMemoryClientRegistrationRepository(
            ClientRegistration.withRegistrationId("google")
                .clientId("client-id")
                .clientSecret("client-secret")
                .authorizationGrantType(AuthorizationGrantType.AUTHORIZATION_CODE)
                .redirectUri("http://localhost:8088/login/oauth2/code/{registrationId}")
                .authorizationUri("https://accounts.google.com/o/oauth2/v2/auth")
                .tokenUri("https://oauth2.googleapis.com/token")
                .userInfoUri("https://www.googleapis.com/oauth2/v3/userinfo")
                .userNameAttributeName("sub")
                .scope("email", "profile")
                .clientName("Google")
                .build()
        )
    }

    private class FakeResolveOAuthUserUseCase : ResolveOAuthUserUseCase {
        override fun resolve(command: ResolveOAuthUserCommand): ResolveOAuthUserResult {
            return ResolveOAuthUserResult(UserId.newId())
        }
    }

    private companion object {
        val LOGIN_RESULT_URL = LoginResultUrl(URI("http://localhost:8088"))
    }
}
