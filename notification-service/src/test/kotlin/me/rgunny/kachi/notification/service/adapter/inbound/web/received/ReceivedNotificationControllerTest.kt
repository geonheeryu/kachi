package me.rgunny.kachi.notification.service.adapter.inbound.web.received

import java.util.UUID
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import me.rgunny.kachi.notification.application.port.inbound.received.model.ReceivedNotification
import me.rgunny.kachi.notification.application.port.inbound.received.model.ReceivedNotificationPage
import me.rgunny.kachi.notification.application.port.inbound.received.model.ReceivedNotificationQuery
import me.rgunny.kachi.notification.application.port.outbound.notification.model.ReceivedNotificationCursor
import me.rgunny.kachi.notification.domain.NotificationChannel
import me.rgunny.kachi.notification.domain.NotificationId
import me.rgunny.kachi.notification.service.adapter.inbound.web.ApiPaths
import me.rgunny.kachi.notification.service.adapter.inbound.web.response.ErrorCode
import me.rgunny.kachi.notification.service.adapter.inbound.web.security.RejectionResponseWriter
import me.rgunny.kachi.notification.service.adapter.inbound.web.security.ServiceTokenEntryPoint
import me.rgunny.kachi.notification.service.adapter.inbound.web.security.UnauthenticatedEntryPoint
import me.rgunny.kachi.notification.service.config.ApiVersionConfig
import me.rgunny.kachi.notification.service.config.SecurityConfig
import me.rgunny.kachi.notification.service.fake.RecordingListReceivedNotificationsUseCase
import me.rgunny.kachi.notification.service.fixture.NotificationServiceTestFixture.NOW
import me.rgunny.kachi.notification.service.support.JsonBody
import me.rgunny.kachi.notification.service.support.TestTokenIssuer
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
import org.springframework.http.HttpStatus
import org.springframework.test.context.DynamicPropertyRegistry
import org.springframework.test.context.DynamicPropertySource
import org.springframework.test.web.reactive.server.WebTestClient
import tools.jackson.databind.JsonNode

@WebFluxTest(controllers = [ReceivedNotificationController::class])
@ImportAutoConfiguration(ReactiveWebSecurityAutoConfiguration::class)
@Import(
    ApiVersionConfig::class,
    SecurityConfig::class,
    RejectionResponseWriter::class,
    ServiceTokenEntryPoint::class,
    UnauthenticatedEntryPoint::class,
    ReceivedNotificationControllerTest.TestBeans::class
)
@DisplayName("ReceivedNotificationController")
class ReceivedNotificationControllerTest {

    @Autowired
    private lateinit var webTestClient: WebTestClient

    @Autowired
    private lateinit var useCase: RecordingListReceivedNotificationsUseCase

    private val recipientId = UUID.randomUUID().toString()

    @BeforeEach
    fun resetUseCase() = useCase.reset()

    @Test
    @DisplayName("로그인한 사용자가 받은 알림의 첫 페이지를 응답한다")
    fun listFirstPage() {
        val notificationId = NotificationId.newId()
        useCase.page = ReceivedNotificationPage(
            notifications = listOf(
                ReceivedNotification(
                    notificationId = notificationId,
                    channel = NotificationChannel.SLACK,
                    keywords = listOf("nvidia"),
                    message = "[NVIDIA] 새 GPU 발표",
                    requestedAt = NOW
                )
            ),
            next = null
        )

        val data = get(HttpStatus.OK).get("data")

        val notification = data.get("notifications").single()
        assertEquals(notificationId.id.toString(), notification.get("notificationId").asString())
        assertEquals("SLACK", notification.get("channel").asString())
        assertEquals(listOf("nvidia"), notification.get("keywords").toList().map { it.asString() })
        assertEquals("[NVIDIA] 새 GPU 발표", notification.get("message").asString())
        assertEquals(NOW.toString(), notification.get("requestedAt").asString())
        assertTrue(data.get("nextCursor").isNull)
        assertEquals(listOf(ReceivedNotificationQuery(recipientId, after = null, size = 20)), useCase.queries)
    }

    @Test
    @DisplayName("응답의 nextCursor를 넣으면 그 위치 다음을 조회한다")
    fun listNextPage() {
        val next = ReceivedNotificationCursor(NOW, NotificationId.newId())
        useCase.page = ReceivedNotificationPage(notifications = emptyList(), next = next)
        val nextCursor = get(HttpStatus.OK, "size" to "1").get("data").get("nextCursor").asString()

        get(HttpStatus.OK, "size" to "1", "cursor" to nextCursor)

        assertEquals(ReceivedNotificationQuery(recipientId, after = next, size = 1), useCase.queries.last())
    }

    @Test
    @DisplayName("주소에 다른 사용자를 적어도 토큰의 사용자로만 조회한다")
    fun ignoreRecipientParameter() {
        get(HttpStatus.OK, "recipientId" to "other-user")

        assertEquals(listOf(recipientId), useCase.queries.map { it.recipientId })
    }

    @ParameterizedTest
    @ValueSource(strings = ["size=0", "size=101", "size=many", "cursor=unknown"])
    @DisplayName("크기나 위치가 틀리면 400으로 거부하고 조회하지 않는다")
    fun rejectInvalidParameter(parameter: String) {
        val (name, value) = parameter.split('=')

        get(HttpStatus.BAD_REQUEST, name to value)

        assertEquals(emptyList(), useCase.queries)
    }

    @Test
    @DisplayName("토큰이 없으면 401과 공통 오류 본문으로 응답한다")
    fun rejectMissingToken() {
        val body = webTestClient.get().uri(ApiPaths.V1_ME_NOTIFICATIONS)
            .exchange()
            .expectStatus().isUnauthorized
            .expectHeader().valueEquals("WWW-Authenticate", "Bearer")
            .expectBody(String::class.java)
            .returnResult()
            .responseBody

        assertEquals(ErrorCode.ACCESS_TOKEN_REQUIRED.name, JsonBody.parse(body).get("error").get("code").asString())
        assertEquals(emptyList(), useCase.queries)
    }

    private fun get(expected: HttpStatus, vararg parameters: Pair<String, String>): JsonNode {
        val body = webTestClient.get()
            .uri { builder ->
                builder.path(ApiPaths.V1_ME_NOTIFICATIONS)
                parameters.forEach { (name, value) -> builder.queryParam(name, value) }
                builder.build()
            }
            .headers { it.setBearerAuth(issuer.token { subject(recipientId) }) }
            .exchange()
            .expectStatus().isEqualTo(expected)
            .expectBody(String::class.java)
            .returnResult()
            .responseBody

        return JsonBody.parse(body)
    }

    @TestConfiguration(proxyBeanMethods = false)
    class TestBeans {

        @Bean
        fun listReceivedNotificationsUseCase() = RecordingListReceivedNotificationsUseCase()
    }

    private companion object {
        val issuer = TestTokenIssuer()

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
