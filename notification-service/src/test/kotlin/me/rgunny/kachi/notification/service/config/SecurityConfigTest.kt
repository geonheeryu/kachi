package me.rgunny.kachi.notification.service.config

import com.nimbusds.jwt.JWTClaimsSet
import java.security.MessageDigest
import java.util.Base64
import java.util.Date
import java.util.HexFormat
import kotlin.test.assertEquals
import me.rgunny.kachi.notification.service.adapter.inbound.web.ApiPaths
import me.rgunny.kachi.notification.service.adapter.inbound.web.received.ReceivedNotificationController
import me.rgunny.kachi.notification.service.adapter.inbound.web.security.RejectionResponseWriter
import me.rgunny.kachi.notification.service.adapter.inbound.web.security.ServiceTokenAuthenticationFilter
import me.rgunny.kachi.notification.service.adapter.inbound.web.security.ServiceTokenEntryPoint
import me.rgunny.kachi.notification.service.adapter.inbound.web.security.UnauthenticatedEntryPoint
import me.rgunny.kachi.notification.service.fake.RecordingListReceivedNotificationsUseCase
import me.rgunny.kachi.notification.service.fixture.NotificationServiceTestFixture.NOW
import me.rgunny.kachi.notification.service.support.TestTokenIssuer
import org.junit.jupiter.api.AfterAll
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.CsvSource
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

@WebFluxTest(controllers = [ReceivedNotificationController::class])
@ImportAutoConfiguration(ReactiveWebSecurityAutoConfiguration::class)
@Import(
    ApiVersionConfig::class,
    SecurityConfig::class,
    RejectionResponseWriter::class,
    ServiceTokenEntryPoint::class,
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
    @DisplayName("관리자는 받은 알림을 읽을 수 없다")
    fun rejectAdminToken() {
        assertEquals(HttpStatus.FORBIDDEN, call(adminToken()))
    }

    @ParameterizedTest
    @CsvSource("GET, /api/v1/admin/notifications", "POST, /api/v1/admin/notification-outboxes/1/recover")
    @DisplayName("운영 API는 관리자만 부를 수 있다")
    fun permitOnlyAdmin(method: String, path: String) {
        val httpMethod = HttpMethod.valueOf(method)

        // slice에 이 경로의 handler가 없어 404 (filter chain 통과 여부만 검증)
        assertEquals(HttpStatus.NOT_FOUND, call(adminToken(), path, httpMethod))
        assertEquals(HttpStatus.FORBIDDEN, call(issuer.token(), path, httpMethod))
        assertEquals(HttpStatus.UNAUTHORIZED, call(token = null, path, httpMethod))
    }

    @Test
    @DisplayName("접수 API는 서비스 토큰이 있으면 부를 수 있다")
    fun permitServiceToken() {
        // slice에 이 경로의 handler가 없어 404 (filter chain 통과 여부만 검증)
        SERVICE_TOKENS.forEach { requestNotification(it).expectStatus().isNotFound }
    }

    @Test
    @DisplayName("접수 API는 서비스 토큰이 없거나 모르는 값이면 로그인한 사용자와 관리자도 401이다")
    fun rejectWithoutServiceToken() {
        listOf(null, "", "unknown", HASHES.first()).forEach { serviceToken ->
            listOf(null, issuer.token(), adminToken()).forEach { accessToken ->
                requestNotification(serviceToken, accessToken)
                    .expectStatus().isUnauthorized
                    .expectBody().jsonPath("$.error.code").isEqualTo("SERVICE_TOKEN_REQUIRED")
            }
        }
    }

    @Test
    @DisplayName("서비스 토큰으로는 받은 알림 API와 운영 API를 부를 수 없다")
    fun rejectServiceTokenOnOtherApis() {
        listOf(ApiPaths.V1_ME_NOTIFICATIONS, ApiPaths.V1_ADMIN_NOTIFICATIONS).forEach { path ->
            webTestClient.get().uri(path)
                .header(ServiceTokenAuthenticationFilter.HEADER, SERVICE_TOKENS.first())
                .exchange()
                .expectStatus().isUnauthorized
        }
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
            "kid가 없고 서명이 틀린 토큰" to "${header("""{"alg":"RS256"}""")}.e30.$zeroSignature",
            "0으로 채운 서명" to "${header("""{"alg":"RS256","kid":"${TestTokenIssuer.KEY_ID}"}""")}.e30.$zeroSignature",
            "길이가 다른 서명" to "${header("""{"alg":"RS256","kid":"${TestTokenIssuer.KEY_ID}"}""")}.e30.AA"
        )

        tokens.forEach { (name, token) -> assertEquals(HttpStatus.UNAUTHORIZED, call(token), name) }
    }

    @Test
    @DisplayName("kid가 없어도 user-service의 키로 서명한 토큰이면 통과한다")
    fun permitTokenWithoutKeyId() {
        assertEquals(HttpStatus.OK, call(issuer.token(keyId = null)))
        assertEquals(HttpStatus.UNAUTHORIZED, call(issuer.token(signingKey = OTHER_KEY, keyId = null)))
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
    @ValueSource(strings = ["/actuator/health", "/actuator/prometheus"])
    @DisplayName("상태 확인과 지표는 토큰 없이 부를 수 있다")
    fun permitWithoutToken(path: String) {
        // slice에 이 경로의 handler가 없어 404 (filter chain 통과 여부만 검증)
        assertEquals(HttpStatus.NOT_FOUND, call(token = null, path))
    }

    private fun adminToken(): String = issuer.token { claim("role", "ADMIN") }

    private fun requestNotification(serviceToken: String?, accessToken: String? = null): WebTestClient.ResponseSpec {
        return webTestClient.post().uri(ApiPaths.V1_NOTIFICATIONS)
            .headers { headers ->
                serviceToken?.let { headers.set(ServiceTokenAuthenticationFilter.HEADER, it) }
                accessToken?.let(headers::setBearerAuth)
            }
            .exchange()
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
    }

    private companion object {
        val issuer = TestTokenIssuer()
        val OTHER_KEY = TestTokenIssuer.newKey(TestTokenIssuer.KEY_ID)
        val SERVICE_TOKENS = listOf("new-service-token", "old-service-token")
        val HASHES = SERVICE_TOKENS.map {
            HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(it.toByteArray()))
        }

        @JvmStatic
        @DynamicPropertySource
        fun userService(registry: DynamicPropertyRegistry) {
            registry.add("kachi.notification.jwk-set.user-service-base-url") { issuer.baseUrl }
            registry.add("${ServiceTokenHashProperties.PREFIX}.notification-request") { HASHES.joinToString(",") }
        }

        @JvmStatic
        @AfterAll
        fun stopIssuer() = issuer.close()
    }
}
