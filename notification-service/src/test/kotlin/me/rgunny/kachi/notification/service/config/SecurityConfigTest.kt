package me.rgunny.kachi.notification.service.config

import com.nimbusds.jwt.JWTClaimsSet
import java.time.Clock
import java.time.Duration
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

    /** 앞 테스트가 받아 둔 공개 키를 버리는 함수. */
    @BeforeEach
    fun discardKeys() {
        issuer.reset()
        clock.advance(KEY_CACHE_TTL)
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

        assertEquals(HttpStatus.INTERNAL_SERVER_ERROR, call(issuer.token()))
    }

    @Test
    @DisplayName("user-service가 제공을 멈춘 키로 서명한 토큰은 받아 둔 지 5분이 지나면 401이다")
    fun rejectTokenSignedWithWithdrawnKey() {
        assertEquals(HttpStatus.OK, call(issuer.token()))
        issuer.publish(TestTokenIssuer.newKey("new-key"))
        issuer.withdrawFirstKey()

        clock.advance(KEY_CACHE_TTL.minusMillis(1))
        assertEquals(HttpStatus.OK, call(issuer.token()))
        clock.advance(Duration.ofMillis(1))
        assertEquals(HttpStatus.UNAUTHORIZED, call(issuer.token()))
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
        val KEY_CACHE_TTL: Duration = Duration.ofMinutes(5)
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
