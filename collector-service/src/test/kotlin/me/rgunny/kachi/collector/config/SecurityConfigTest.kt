package me.rgunny.kachi.collector.config

import com.nimbusds.jwt.JWTClaimsSet
import me.rgunny.kachi.collector.adapter.inbound.web.ApiPaths
import me.rgunny.kachi.collector.adapter.inbound.web.CollectorOutboxAdminController
import me.rgunny.kachi.collector.adapter.inbound.web.security.UnauthenticatedEntryPoint
import me.rgunny.kachi.collector.fake.RecordingFindCollectorOutboxesUseCase
import me.rgunny.kachi.collector.fake.RecordingRecoverCollectorOutboxUseCase
import me.rgunny.kachi.collector.fixture.CollectorTestFixture.NOW
import me.rgunny.kachi.collector.support.TestTokenIssuer
import org.junit.jupiter.api.AfterAll
import org.junit.jupiter.api.BeforeEach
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
import org.springframework.http.HttpHeaders
import org.springframework.http.HttpMethod
import org.springframework.http.HttpStatus
import org.springframework.test.context.DynamicPropertyRegistry
import org.springframework.test.context.DynamicPropertySource
import org.springframework.test.web.reactive.server.WebTestClient
import java.util.Base64
import java.util.Date
import kotlin.test.assertEquals

@WebFluxTest(controllers = [CollectorOutboxAdminController::class])
@ImportAutoConfiguration(ReactiveWebSecurityAutoConfiguration::class)
@Import(
    ApiVersionConfig::class,
    SecurityConfig::class,
    UnauthenticatedEntryPoint::class,
    SecurityConfigTest.TestBeans::class
)
@DisplayName("SecurityConfig")
class SecurityConfigTest @Autowired constructor(private val webTestClient: WebTestClient) {

    @BeforeEach
    fun resetIssuer() {
        issuer.available = true
    }

    @Test
    @DisplayName("관리자의 access token으로 운영 API를 부를 수 있다")
    fun permitAdminToken() {
        assertEquals(HttpStatus.OK, call(issuer.token()))
    }

    @Test
    @DisplayName("토큰이 없거나 유효하지 않으면 401과 공통 오류 본문으로 답한다")
    fun rejectMissingToken() {
        listOf(null, issuer.token(signingKey = OTHER_KEY), "not-a-jwt").forEach { token ->
            webTestClient.get().uri(ApiPaths.V1_ADMIN_COLLECTOR_OUTBOXES)
                .headers { headers -> token?.let(headers::setBearerAuth) }
                .exchange()
                .expectStatus().isUnauthorized
                .expectHeader().valueEquals(HttpHeaders.WWW_AUTHENTICATE, "Bearer")
                .expectBody().jsonPath("$.error.code").isEqualTo("ACCESS_TOKEN_REQUIRED")
        }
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
            "만료된 토큰" to { expirationTime(Date.from(NOW)) }
        )

        customizations.forEach { (name, customize) ->
            assertEquals(HttpStatus.UNAUTHORIZED, call(issuer.token(customize = customize)), name)
        }
        assertEquals(HttpStatus.UNAUTHORIZED, call(issuer.token(signingKey = OTHER_KEY)), "다른 키로 서명한 토큰")
    }

    @Test
    @DisplayName("형식이 잘못됐거나 서명이 틀린 토큰은 401이다")
    fun rejectUnverifiableTokens() {
        val zeroSignature = Base64.getUrlEncoder().withoutPadding().encodeToString(ByteArray(256))
        val tokens = mapOf(
            "JWT가 아닌 값" to "not-a-jwt",
            "모르는 알고리즘" to "${header("""{"alg":"X"}""")}.e30.AA",
            "서명하지 않은 토큰" to "${header("""{"alg":"none"}""")}.e30.",
            "암호화한 토큰" to "${header("""{"alg":"RSA-OAEP-256","enc":"A256GCM"}""")}.AA.AA.AA.AA",
            "본문을 인코딩하지 않는다는 헤더" to "${header("""{"alg":"RS256","b64":false,"crit":["b64"]}""")}.e30.$zeroSignature",
            "kid가 없고 서명이 틀린 토큰" to "${header("""{"alg":"RS256"}""")}.e30.$zeroSignature",
            "0으로 채운 서명" to "${header("""{"alg":"RS256","kid":"${TestTokenIssuer.KEY_ID}"}""")}.e30.$zeroSignature",
            "길이가 다른 서명" to "${header("""{"alg":"RS256","kid":"${TestTokenIssuer.KEY_ID}"}""")}.e30.AA"
        )

        tokens.forEach { (name, token) -> assertEquals(HttpStatus.UNAUTHORIZED, call(token), name) }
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

        assertEquals(HttpStatus.INTERNAL_SERVER_ERROR, call(issuer.token(signingKey = TestTokenIssuer.newKey("unknown-key"))))
    }

    @ParameterizedTest
    @ValueSource(
        strings = [
            "/api/v1/internal/collector/outboxes", "/api/v1/unknown", "/api/v2/admin/collector/outboxes",
            "/api/1/admin/collector/outboxes", "/actuator/env", "/logout"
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

    private fun header(json: String): String {
        return Base64.getUrlEncoder().withoutPadding().encodeToString(json.toByteArray())
    }

    private fun call(token: String?, path: String = ApiPaths.V1_ADMIN_COLLECTOR_OUTBOXES): HttpStatus {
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
        fun findCollectorOutboxesUseCase() = RecordingFindCollectorOutboxesUseCase()

        @Bean
        fun recoverCollectorOutboxUseCase() = RecordingRecoverCollectorOutboxUseCase()
    }

    private companion object {
        val issuer = TestTokenIssuer()
        val OTHER_KEY = TestTokenIssuer.newKey(TestTokenIssuer.KEY_ID)

        @JvmStatic
        @DynamicPropertySource
        fun userService(registry: DynamicPropertyRegistry) {
            registry.add("kachi.collector.clients.user-service.base-url") { issuer.baseUrl }
        }

        @JvmStatic
        @AfterAll
        fun stopIssuer() = issuer.close()
    }
}
