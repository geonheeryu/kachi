package me.rgunny.kachi.notification.service.adapter.inbound.web.admin

import kotlin.test.assertEquals
import me.rgunny.kachi.notification.application.port.inbound.admin.model.ResendNotificationCommand
import me.rgunny.kachi.notification.application.port.inbound.admin.model.ResendNotificationResult
import me.rgunny.kachi.notification.domain.NotificationId
import me.rgunny.kachi.notification.exception.NotificationNotFoundException
import me.rgunny.kachi.notification.exception.NotificationResendCountMismatchException
import me.rgunny.kachi.notification.service.adapter.inbound.web.ApiPaths
import me.rgunny.kachi.notification.service.adapter.inbound.web.response.ErrorCode
import me.rgunny.kachi.notification.service.config.ApiVersionConfig
import me.rgunny.kachi.notification.service.fake.RecordingResendNotificationUseCase
import me.rgunny.kachi.notification.service.fixture.NotificationServiceTestFixture.NOW
import me.rgunny.kachi.notification.service.support.JsonBody
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.ValueSource
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.security.oauth2.server.resource.autoconfigure.reactive.ReactiveOAuth2ResourceServerAutoConfiguration
import org.springframework.boot.test.context.TestConfiguration
import org.springframework.boot.webflux.test.autoconfigure.WebFluxTest
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Import
import org.springframework.http.HttpStatus
import org.springframework.http.MediaType
import org.springframework.test.web.reactive.server.WebTestClient
import tools.jackson.databind.JsonNode

@WebFluxTest(
    controllers = [NotificationResendController::class],
    excludeAutoConfiguration = [ReactiveOAuth2ResourceServerAutoConfiguration::class]
)
@Import(ApiVersionConfig::class, NotificationResendControllerTest.TestBeans::class)
@DisplayName("NotificationResendController")
class NotificationResendControllerTest {

    @Autowired
    private lateinit var webTestClient: WebTestClient

    @Autowired
    private lateinit var useCase: RecordingResendNotificationUseCase

    private val originalId = NotificationId.newId()

    @BeforeEach
    fun resetUseCase() {
        useCase.commands.clear()
        useCase.result = null
        useCase.failure = null
    }

    @Test
    @DisplayName("운영자가 본 횟수와 사유를 넘기고 새로 접수한 알림을 응답한다")
    fun resend() {
        val createdId = NotificationId.newId()
        useCase.result = ResendNotificationResult(createdId, originalId, resendCount = 2, requestedAt = NOW)

        val data = post("""{"seenResendCount": 1, "reason": "customer request"}""", HttpStatus.ACCEPTED).get("data")

        assertEquals(createdId.id.toString(), data.get("notificationId").asString())
        assertEquals(originalId.id.toString(), data.get("originalId").asString())
        assertEquals(2, data.get("resendCount").asInt())
        assertEquals(NOW.toString(), data.get("requestedAt").asString())
        assertEquals(
            listOf(ResendNotificationCommand(originalId, seenResendCount = 1, reason = "customer request")),
            useCase.commands,
        )
    }

    @Test
    @DisplayName("횟수가 다르면 409와 저장된 횟수를 응답한다")
    fun rejectCountMismatch() {
        useCase.failure = NotificationResendCountMismatchException(originalId, currentResendCount = 3)

        val error = post("""{"seenResendCount": 1, "reason": "customer request"}""", HttpStatus.CONFLICT).get("error")

        assertEquals(ErrorCode.RESEND_COUNT_MISMATCH.name, error.get("code").asString())
        assertEquals(3, error.get("details").get("currentResendCount").asInt())
    }

    @Test
    @DisplayName("원래 알림이 없으면 404로 응답한다")
    fun rejectUnknownNotification() {
        useCase.failure = NotificationNotFoundException(originalId)

        val error = post("""{"seenResendCount": 0, "reason": "customer request"}""", HttpStatus.NOT_FOUND).get("error")

        assertEquals(ErrorCode.NOT_FOUND.name, error.get("code").asString())
    }

    @ParameterizedTest
    @ValueSource(
        strings = [
            """{"reason": "customer request"}""",
            """{"seenResendCount": -1, "reason": "customer request"}""",
            """{"seenResendCount": 0}""",
            """{"seenResendCount": 0, "reason": " "}""",
        ]
    )
    @DisplayName("횟수나 사유가 없거나 틀리면 400으로 거부하고 접수하지 않는다")
    fun rejectInvalidRequest(body: String) {
        val error = post(body, HttpStatus.BAD_REQUEST).get("error")

        assertEquals(ErrorCode.INVALID_REQUEST.name, error.get("code").asString())
        assertEquals(emptyList(), useCase.commands)
    }

    @Test
    @DisplayName("500자를 넘는 사유는 400으로 거부한다")
    fun rejectLongReason() {
        val error = post("""{"seenResendCount": 0, "reason": "${"a".repeat(501)}"}""", HttpStatus.BAD_REQUEST).get("error")

        assertEquals("reason", error.get("errors").get(0).get("field").asString())
    }

    private fun post(body: String, expected: HttpStatus): JsonNode {
        val response = webTestClient.post()
            .uri(ApiPaths.V1_ADMIN_NOTIFICATION_RESEND, originalId.id)
            .contentType(MediaType.APPLICATION_JSON)
            .bodyValue(body)
            .exchange()
            .expectStatus().isEqualTo(expected)
            .expectBody(String::class.java)
            .returnResult()
            .responseBody

        return JsonBody.parse(response)
    }

    @TestConfiguration(proxyBeanMethods = false)
    class TestBeans {

        @Bean
        fun resendNotificationUseCase(): RecordingResendNotificationUseCase {
            return RecordingResendNotificationUseCase()
        }
    }
}
