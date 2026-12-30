package me.rgunny.kachi.user.config

import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import org.springframework.boot.context.properties.bind.Bindable
import org.springframework.boot.context.properties.bind.Binder
import org.springframework.boot.context.properties.bind.PropertySourcesPlaceholdersResolver
import org.springframework.boot.context.properties.source.ConfigurationPropertySources
import org.springframework.boot.env.YamlPropertySourceLoader
import org.springframework.boot.security.oauth2.client.autoconfigure.OAuth2ClientProperties
import org.springframework.core.env.MapPropertySource
import org.springframework.core.env.MutablePropertySources
import org.springframework.core.io.ClassPathResource
import kotlin.test.assertEquals
import kotlin.test.assertNotNull

@DisplayName("OAuth2 client registration")
class OAuth2ClientRegistrationTest {

    @Test
    @DisplayName("Google, Kakao, Naver client registration 설정을 바인딩한다")
    fun bindOAuth2ClientRegistrations() {
        val properties = bindLocalOAuth2Client(emptyMap())

        val google = assertNotNull(properties.registration["google"])
        assertEquals("local-google-client-id", google.clientId)
        assertEquals("local-google-client-secret", google.clientSecret)
        assertEquals("http://localhost:8088/login/oauth2/code/{registrationId}", google.redirectUri)
        assertEquals(setOf("email", "profile"), google.scope)

        val kakao = assertNotNull(properties.registration["kakao"])
        assertEquals("local-kakao-client-id", kakao.clientId)
        assertEquals("local-kakao-client-secret", kakao.clientSecret)
        assertEquals("client_secret_post", kakao.clientAuthenticationMethod)
        assertEquals("authorization_code", kakao.authorizationGrantType)
        assertEquals("http://localhost:8088/login/oauth2/code/{registrationId}", kakao.redirectUri)
        assertEquals(setOf("profile_nickname", "account_email"), kakao.scope)

        val kakaoProvider = assertNotNull(properties.provider["kakao"])
        assertEquals("https://kauth.kakao.com/oauth/authorize", kakaoProvider.authorizationUri)
        assertEquals("https://kauth.kakao.com/oauth/token", kakaoProvider.tokenUri)
        assertEquals("https://kapi.kakao.com/v2/user/me", kakaoProvider.userInfoUri)
        assertEquals("id", kakaoProvider.userNameAttribute)

        val naver = assertNotNull(properties.registration["naver"])
        assertEquals("local-naver-client-id", naver.clientId)
        assertEquals("local-naver-client-secret", naver.clientSecret)
        assertEquals("authorization_code", naver.authorizationGrantType)
        assertEquals("http://localhost:8088/login/oauth2/code/{registrationId}", naver.redirectUri)
        assertEquals(setOf("name", "email", "nickname"), naver.scope)
        assertEquals("Naver", naver.clientName)

        val naverProvider = assertNotNull(properties.provider["naver"])
        assertEquals("https://nid.naver.com/oauth2.0/authorize", naverProvider.authorizationUri)
        assertEquals("https://nid.naver.com/oauth2.0/token", naverProvider.tokenUri)
        assertEquals("https://openapi.naver.com/v1/nid/me", naverProvider.userInfoUri)
        assertEquals("response", naverProvider.userNameAttribute)
    }

    @Test
    @DisplayName("환경변수가 있으면 Google, Kakao, Naver의 client id와 secret을 그 값으로 바인딩한다")
    fun bindClientCredentialsFromEnvironment() {
        val properties = bindLocalOAuth2Client(
            mapOf(
                "GOOGLE_CLIENT_ID" to "fake-google-client-id",
                "GOOGLE_CLIENT_SECRET" to "fake-google-client-secret",
                "KAKAO_CLIENT_ID" to "fake-kakao-client-id",
                "KAKAO_CLIENT_SECRET" to "fake-kakao-client-secret",
                "NAVER_CLIENT_ID" to "fake-naver-client-id",
                "NAVER_CLIENT_SECRET" to "fake-naver-client-secret"
            )
        )

        val google = assertNotNull(properties.registration["google"])
        assertEquals("fake-google-client-id", google.clientId)
        assertEquals("fake-google-client-secret", google.clientSecret)

        val kakao = assertNotNull(properties.registration["kakao"])
        assertEquals("fake-kakao-client-id", kakao.clientId)
        assertEquals("fake-kakao-client-secret", kakao.clientSecret)

        val naver = assertNotNull(properties.registration["naver"])
        assertEquals("fake-naver-client-id", naver.clientId)
        assertEquals("fake-naver-client-secret", naver.clientSecret)
    }

    /**
     * [variables]를 유일한 환경변수 출처로 두고 `spring.security.oauth2.client`를 바인딩하는 함수.
     *
     * `application-local.yaml`을 `application.yaml`보다 앞에 두는 것은 Spring Boot의 profile 파일 우선순위를 따른 것이다.
     */
    private fun bindLocalOAuth2Client(variables: Map<String, Any>): OAuth2ClientProperties {
        val sources = MutablePropertySources()
        sources.addFirst(MapPropertySource("variables", variables))
        val loader = YamlPropertySourceLoader()
        listOf("application-local", "application").forEach { name ->
            loader.load(name, ClassPathResource("$name.yaml"))
                .forEach { sources.addLast(it) }
        }

        return Binder(ConfigurationPropertySources.from(sources), PropertySourcesPlaceholdersResolver(sources))
            .bind("spring.security.oauth2.client", Bindable.of(OAuth2ClientProperties::class.java))
            .get()
    }
}
