package me.rgunny.kachi.notification.service.config

import com.nimbusds.jwt.JWTClaimsSet
import java.time.Clock
import java.util.Base64
import java.util.Date
import kotlin.test.assertEquals
import me.rgunny.kachi.notification.service.adapter.inbound.web.ApiPaths
import me.rgunny.kachi.notification.service.adapter.inbound.web.received.ReceivedNotificationController
import me.rgunny.kachi.notification.service.adapter.inbound.web.security.UnauthenticatedEntryPoint
import me.rgunny.kachi.notification.service.fake.RecordingListReceivedNotificationsUseCase
import me.rgunny.kachi.notification.service.fixture.NotificationServiceTestFixture.NOW
import me.rgunny.kachi.notification.service.support.MutableClock
import me.rgunny.kachi.notification.service.support.TestTokenIssuer
import org.junit.jupiter.api.AfterAll
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.CsvSource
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

@WebFluxTest(controllers = [ReceivedNotificationController::class])
@ImportAutoConfiguration(ReactiveWebSecurityAutoConfiguration::class)
@Import(
    ApiVersionConfig::class,
    SecurityConfig::class,
    UnauthenticatedEntryPoint::class,
    SecurityConfigTest.TestBeans::class
)
@DisplayName("SecurityConfig")
class SecurityConfigTest {

    @Autowired
    private lateinit var webTestClient: WebTestClient

    @BeforeEach
    fun resetIssuer() {
        issuer.available = true
    }

    @Test
    @DisplayName("사용자가 아닌 역할의 토큰은 403이다")
    fun rejectAdminToken() {
        assertEquals(HttpStatus.FORBIDDEN, call(issuer.token { claim("role", "ADMIN") }))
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
            "만료된 지 1분이 지난 토큰" to { expirationTime(Date.from(clock.instant().minusSeconds(61))) }
        )

        assertEquals(HttpStatus.OK, call(issuer.token()))
        customizations.forEach { (name, customize) ->
            assertEquals(HttpStatus.UNAUTHORIZED, call(issuer.token(customize = customize)), name)
        }
        assertEquals(HttpStatus.UNAUTHORIZED, call(issuer.token(signingKey = OTHER_KEY)), "다른 키로 서명한 토큰")
    }

    @Test
    @DisplayName("access token의 모양이 아닌 값은 401이다")
    fun rejectMalformedTokens() {
        val zeroSignature = Base64.getUrlEncoder().withoutPadding().encodeToString(ByteArray(256))
        val tokens = mapOf(
            "JWT가 아닌 값" to "not-a-jwt",
            "모르는 알고리즘" to "${header("""{"alg":"X"}""")}.e30.AA",
            "서명하지 않은 토큰" to "${header("""{"alg":"none"}""")}.e30.",
            "암호화한 토큰" to "${header("""{"alg":"RSA-OAEP-256","enc":"A256GCM"}""")}.AA.AA.AA.AA",
            "본문을 인코딩하지 않는다는 헤더" to "${header("""{"alg":"RS256","b64":false,"crit":["b64"]}""")}.e30.$zeroSignature",
            "kid가 없는 토큰" to "${header("""{"alg":"RS256"}""")}.e30.$zeroSignature",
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
    @CsvSource(
        "GET, /api/1/me/notifications", "GET, /api/v2/me/notifications", "GET, /api/v1/me/notifications/1",
        "POST, /api/v1/me/notifications", "GET, /api/v1/notifications", "POST, /api/1/notifications",
        "GET, /api/1/admin/notifications", "GET, /api/v1/unknown", "GET, /actuator/env", "GET, /logout"
    )
    @DisplayName("허락한다고 적지 않은 경로는 로그인한 사용자도 부를 수 없다")
    fun rejectUnlistedPath(method: String, path: String) {
        assertEquals(HttpStatus.FORBIDDEN, call(issuer.token(), path, HttpMethod.valueOf(method)))
        assertEquals(HttpStatus.UNAUTHORIZED, call(token = null, path, HttpMethod.valueOf(method)))
    }

    @ParameterizedTest
    @CsvSource(
        "GET, /actuator/health", "GET, /actuator/prometheus", "POST, /api/v1/notifications",
        "GET, /api/v1/admin/notifications", "POST, /api/v1/admin/notification-outboxes/1/recover"
    )
    @DisplayName("상태 확인과 지표, 접수 API, 운영 API는 토큰 없이 부를 수 있다")
    fun permitWithoutToken(method: String, path: String) {
        // slice에 이 경로의 handler가 없어 404 (filter chain 통과 여부만 검증)
        assertEquals(HttpStatus.NOT_FOUND, call(token = null, path, HttpMethod.valueOf(method)))
    }

    private fun header(json: String): String {
        return Base64.getUrlEncoder().withoutPadding().encodeToString(json.toByteArray())
    }

    private fun call(
        token: String?,
        path: String = ApiPaths.V1_ME_NOTIFICATIONS,
        method: HttpMethod = HttpMethod.GET
    ): HttpStatus {
        val status = webTestClient.method(method).uri(path)
            .headers { headers -> token?.let(headers::setBearerAuth) }
            .exchange()
            .returnResult(String::class.java)
            .status

        return HttpStatus.valueOf(status.value())
    }

    @TestConfiguration(proxyBeanMethods = false)
    class TestBeans {

        @Bean
        fun listReceivedNotificationsUseCase() = RecordingListReceivedNotificationsUseCase()

        @Bean
        fun clock(): Clock = clock
    }

    private companion object {
        val clock = MutableClock(NOW)
        val issuer = TestTokenIssuer(clock)
        val OTHER_KEY = TestTokenIssuer.newKey(TestTokenIssuer.KEY_ID)

        @JvmStatic
        @DynamicPropertySource
        fun userService(registry: DynamicPropertyRegistry) {
            registry.add("kachi.notification.jwk-set.user-service-base-url") { issuer.baseUrl }
        }

        @JvmStatic
        @AfterAll
        fun stopIssuer() = issuer.close()
    }
}
