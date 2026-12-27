package me.rgunny.kachi.story.config

import com.nimbusds.jwt.JWTClaimsSet
import me.rgunny.kachi.story.adapter.inbound.web.ApiPaths
import me.rgunny.kachi.story.adapter.inbound.web.StoryOutboxAdminController
import me.rgunny.kachi.story.fake.RecordingFindStoryOutboxesUseCase
import me.rgunny.kachi.story.fake.RecordingRecoverStoryOutboxUseCase
import me.rgunny.kachi.story.fixture.StoryTestFixture.NOW
import me.rgunny.kachi.story.support.TestTokenIssuer
import org.junit.jupiter.api.AfterAll
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.ValueSource
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.autoconfigure.ImportAutoConfiguration
import org.springframework.boot.security.autoconfigure.web.reactive.ReactiveWebSecurityAutoConfiguration
import org.springframework.boot.test.context.TestConfiguration
import org.springframework.boot.webflux.test.autoconfigure.WebFluxTest
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Import
import org.springframework.http.HttpMethod
import org.springframework.http.HttpStatus
import org.springframework.test.context.DynamicPropertyRegistry
import org.springframework.test.context.DynamicPropertySource
import org.springframework.test.web.reactive.server.WebTestClient
import java.time.Duration
import java.util.Date
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

@WebFluxTest(controllers = [StoryOutboxAdminController::class])
@ImportAutoConfiguration(ReactiveWebSecurityAutoConfiguration::class)
@Import(ApiVersionConfig::class, SecurityConfig::class, SecurityConfigTest.TestBeans::class)
@DisplayName("SecurityConfig")
class SecurityConfigTest @Autowired constructor(private val webTestClient: WebTestClient) {

    @Test
    @DisplayName("관리자의 access token으로 운영 API를 부를 수 있다")
    fun permitAdminToken() {
        assertEquals(HttpStatus.OK, call(issuer.token()))
    }

    @Test
    @DisplayName("토큰이 없으면 401이다")
    fun rejectMissingToken() {
        assertEquals(HttpStatus.UNAUTHORIZED, call(token = null))
    }

    @Test
    @DisplayName("관리자가 아닌 사용자의 토큰은 403이다")
    fun rejectUserToken() {
        assertEquals(HttpStatus.FORBIDDEN, call(issuer.token { claim("role", "USER") }))
    }

    @Test
    @DisplayName("user-service가 access token으로 발급하지 않은 토큰은 401이다")
    fun rejectOtherTokens() {
        val customizations = mapOf<String, JWTClaimsSet.Builder.() -> Unit>(
            "refresh token" to { claim("type", "REFRESH") },
            "종류가 없는 토큰" to { claim("type", null) },
            "다른 발급자" to { issuer("other-issuer") },
            "다른 곳에 보낸 토큰" to { audience("other-api") },
            "받을 곳이 없는 토큰" to { audience(emptyList()) },
            "만료된 토큰" to { expirationTime(Date.from(NOW.plus(Duration.ofMinutes(15)))) }
        )

        customizations.forEach { (name, customize) ->
            assertEquals(HttpStatus.UNAUTHORIZED, call(issuer.token(customize = customize)), name)
        }
        assertEquals(HttpStatus.UNAUTHORIZED, call(issuer.token(signingKey = OTHER_KEY)), "다른 키로 서명한 토큰")
        assertEquals(HttpStatus.UNAUTHORIZED, call("not-a-jwt"), "JWT가 아닌 값")
    }

    @Test
    @DisplayName("user-service가 새로 제공하는 키로 서명한 토큰도 통과한다")
    fun permitTokenSignedWithNewKey() {
        assertEquals(HttpStatus.OK, call(issuer.token()))
        val newKey = TestTokenIssuer.newKey("new-key")
        issuer.publish(newKey)

        assertEquals(HttpStatus.OK, call(issuer.token(signingKey = newKey)))
    }

    @Test
    @DisplayName("공개 키를 받지 못하면 500이다")
    fun failWhenKeysAreUnavailable() {
        issuer.available = false
        try {
            assertEquals(HttpStatus.INTERNAL_SERVER_ERROR, call(issuer.token(signingKey = TestTokenIssuer.newKey("unknown-key"))))
        } finally {
            issuer.available = true
        }
    }

    @Test
    @DisplayName("공개 키를 받을 user-service의 주소가 비어 있으면 실패한다")
    fun rejectBlankUserServiceBaseUrl() {
        val properties = JwkSetProperties(userServiceBaseUrl = " ", timeout = Duration.ofSeconds(3))

        assertFailsWith<IllegalArgumentException> { SecurityConfig().jwkSetTimeoutCustomizer(properties) }
    }

    @ParameterizedTest
    @ValueSource(
        strings = [
            "/api/v1/internal/story-outboxes", "/api/v1/unknown", "/api/v2/admin/story-outboxes",
            "/api/1/admin/story-outboxes", "/actuator/env", "/logout"
        ]
    )
    @DisplayName("허락한다고 적지 않은 경로는 관리자도 부를 수 없다")
    fun rejectUnlistedPath(path: String) {
        assertEquals(HttpStatus.FORBIDDEN, call(issuer.token(), path))
        assertEquals(HttpStatus.UNAUTHORIZED, call(token = null, path))
    }

    @ParameterizedTest
    @ValueSource(strings = ["/actuator/health", "/actuator/prometheus"])
    @DisplayName("상태 확인과 지표는 토큰 없이 부를 수 있다")
    fun permitHealthAndMetrics(path: String) {
        // slice에 actuator endpoint가 없어 404 (filter chain 통과 여부만 검증)
        assertEquals(HttpStatus.NOT_FOUND, call(token = null, path))
    }

    private fun call(token: String?, path: String = ApiPaths.V1_ADMIN_STORY_OUTBOXES): HttpStatus {
        val status = webTestClient.method(HttpMethod.GET).uri(path)
            .headers { headers -> token?.let(headers::setBearerAuth) }
            .exchange()
            .returnResult(String::class.java)
            .status

        return HttpStatus.valueOf(status.value())
    }

    @TestConfiguration
    class TestBeans {

        @Bean
        fun findStoryOutboxesUseCase() = RecordingFindStoryOutboxesUseCase()

        @Bean
        fun recoverStoryOutboxUseCase() = RecordingRecoverStoryOutboxUseCase()
    }

    private companion object {
        val issuer = TestTokenIssuer()
        val OTHER_KEY = TestTokenIssuer.newKey(TestTokenIssuer.KEY_ID)

        @JvmStatic
        @DynamicPropertySource
        fun userService(registry: DynamicPropertyRegistry) {
            registry.add("kachi.story.jwk-set.user-service-base-url") { issuer.baseUrl }
        }

        @JvmStatic
        @AfterAll
        fun stopIssuer() = issuer.close()
    }
}
