package me.rgunny.kachi.notification.service.adapter.inbound.web.admin

import kotlin.test.assertEquals
import kotlin.test.assertTrue
import me.rgunny.kachi.notification.application.port.inbound.resend.model.ResendAccepted
import me.rgunny.kachi.notification.application.port.inbound.resend.model.ResendCountMismatched
import me.rgunny.kachi.notification.application.port.inbound.resend.model.ResendNotAttempted
import me.rgunny.kachi.notification.application.port.inbound.resend.model.ResendNotificationsCommand
import me.rgunny.kachi.notification.application.port.inbound.resend.model.ResendOutcomeUnknown
import me.rgunny.kachi.notification.application.port.inbound.resend.model.ResendTarget
import me.rgunny.kachi.notification.application.port.inbound.resend.model.ResendTargetNotFound
import me.rgunny.kachi.notification.domain.NotificationId
import me.rgunny.kachi.notification.service.adapter.inbound.web.ApiPaths
import me.rgunny.kachi.notification.service.adapter.inbound.web.response.ErrorCode
import me.rgunny.kachi.notification.service.fake.RecordingResendNotificationsUseCase
import me.rgunny.kachi.notification.service.fixture.NotificationServiceTestFixture.ADMIN_ID
import me.rgunny.kachi.notification.service.support.AdminApiTestBase
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.NullSource
import org.junit.jupiter.params.provider.ValueSource
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.TestConfiguration
import org.springframework.boot.webflux.test.autoconfigure.WebFluxTest
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Import
import org.springframework.http.HttpStatus
import tools.jackson.databind.JsonNode

@WebFluxTest(controllers = [NotificationBulkResendController::class])
@Import(NotificationBulkResendControllerTest.TestBeans::class)
@DisplayName("NotificationBulkResendController")
class NotificationBulkResendControllerTest : AdminApiTestBase() {

    @Autowired
    private lateinit var useCase: RecordingResendNotificationsUseCase

    private val first = NotificationId.newId()
    private val second = NotificationId.newId()

    @BeforeEach
    fun resetUseCase() {
        useCase.reset()
    }

    @Test
    @DisplayName("고른 알림의 결과를 고른 순서대로 돌려준다")
    fun respondOutcomesInOrder() {
        useCase.outcomes = listOf(ResendTargetNotFound(second), ResendAccepted(first, NotificationId.newId(), resendCount = 3))

        val results = post(body(target(second, 0), target(first, 2)), HttpStatus.OK).results()

        assertEquals(listOf(second.id.toString(), first.id.toString()), results.map { it.get("originalId").asString() })
        assertEquals(listOf("NOT_FOUND", "ACCEPTED"), results.map { it.get("outcome").asString() })
        assertEquals(
            listOf(
                ResendNotificationsCommand(
                    targets = listOf(ResendTarget(second, seenResendCount = 0), ResendTarget(first, seenResendCount = 2)),
                    reason = "customer request",
                )
            ),
            useCase.commands,
        )
    }

    @Test
    @DisplayName("결과마다 정한 값만 함께 돌려준다")
    fun respondValuesOfEachOutcome() {
        val createdId = NotificationId.newId()
        useCase.outcomes = listOf(
            ResendAccepted(first, createdId, resendCount = 2),
            ResendTargetNotFound(first),
            ResendCountMismatched(first, currentResendCount = 5),
            ResendOutcomeUnknown(first),
            ResendNotAttempted(first),
        )

        val results = post(body(target(first, 1)), HttpStatus.OK).results()

        assertEquals(
            listOf(
                Triple("ACCEPTED", createdId.id.toString(), 2),
                Triple("NOT_FOUND", null, null),
                Triple("COUNT_MISMATCH", null, 5),
                Triple("UNKNOWN", null, null),
                Triple("NOT_ATTEMPTED", null, null),
            ),
            results.map { result ->
                Triple(
                    result.get("outcome").asString(),
                    result.get("notificationId").takeUnless { it.isNull }?.asString(),
                    result.get("resendCount").takeUnless { it.isNull }?.asInt(),
                )
            },
        )
    }

    @Test
    @DisplayName("조작한 관리자를 access token에서 읽는다")
    fun passAdminOfToken() {
        post("""{"targets": [${target(first, 0)}], "reason": "customer request", "adminId": "other"}""", HttpStatus.OK)

        assertEquals(listOf(ADMIN_ID), useCase.adminIds)
    }

    @ParameterizedTest
    @NullSource
    @ValueSource(strings = ["kachi-ops"])
    @DisplayName("토큰의 sub가 UUID가 아니면 조작하지 않는다")
    fun rejectSubjectThatIsNotUuid(subject: String?) {
        post(ApiPaths.V1_ADMIN_NOTIFICATIONS_RESEND, body(target(first, 0)), HttpStatus.BAD_REQUEST, adminToken(subject))

        assertEquals(emptyList(), useCase.commands)
    }

    @Test
    @DisplayName("관리자가 아닌 사용자의 요청은 403으로 거부한다")
    fun rejectUser() {
        webTestClient.post()
            .uri(ApiPaths.V1_ADMIN_NOTIFICATIONS_RESEND)
            .headers { it.setBearerAuth(userToken()) }
            .exchange()
            .expectStatus().isForbidden

        assertEquals(emptyList(), useCase.commands)
    }

    @Test
    @DisplayName("100건까지 고를 수 있다")
    fun acceptMaxTargets() {
        post(body(*targets(100)), HttpStatus.OK)

        assertEquals(100, useCase.commands.single().targets.size)
    }

    @Test
    @DisplayName("고른 알림이 없거나 100건을 넘으면 400을 돌려준다")
    fun rejectTargetCount() {
        listOf("""{"reason": "customer request"}""", body(), body(*targets(101))).forEach { body ->
            assertRejected(body, ErrorCode.INVALID_REQUEST)
        }
    }

    @Test
    @DisplayName("같은 알림을 두 번 고르면 400을 돌려준다")
    fun rejectDuplicatedTargets() {
        assertRejected(body(target(first, 0), target(first, 1)), ErrorCode.INVALID_DOMAIN_INPUT)
    }

    @Test
    @DisplayName("식별자나 본 횟수가 빠진 알림이 있으면 400을 돌려준다")
    fun rejectMissingValue() {
        listOf("""{"seenResendCount": 0}""", """{"notificationId": "${second.id}"}""").forEach { target ->
            assertRejected(body(target(first, 0), target), ErrorCode.INVALID_REQUEST)
        }
    }

    @Test
    @DisplayName("본 횟수가 음수인 알림이 있으면 400을 돌려준다")
    fun rejectNegativeCount() {
        assertRejected(body(target(first, 0), target(second, -1)), ErrorCode.INVALID_REQUEST)
    }

    @Test
    @DisplayName("고른 알림에 null이 있으면 400을 돌려준다")
    fun rejectNullTarget() {
        assertRejected(body(target(first, 0), "null"), ErrorCode.INVALID_FORMAT)
    }

    @Test
    @DisplayName("여러 건의 사유가 비었거나 500자를 넘으면 400을 돌려준다")
    fun rejectReason() {
        assertRejected("""{"targets": [${target(first, 0)}]}""", ErrorCode.INVALID_REQUEST)
        listOf(" ", "a".repeat(501)).forEach { reason ->
            assertRejected(body(target(first, 0), reason = reason), ErrorCode.INVALID_REQUEST)
        }
    }

    private fun assertRejected(body: String, expected: ErrorCode) {
        val error = post(body, HttpStatus.BAD_REQUEST).get("error")

        assertEquals(expected.name, error.get("code").asString(), body)
        assertTrue(useCase.commands.isEmpty(), body)
    }

    private fun post(body: String, expected: HttpStatus): JsonNode {
        return post(ApiPaths.V1_ADMIN_NOTIFICATIONS_RESEND, body, expected)
    }

    private fun JsonNode.results(): List<JsonNode> = get("data").get("results").toList()

    private fun targets(count: Int): Array<String> = Array(count) { target(NotificationId.newId(), 0) }

    private fun target(id: NotificationId, seenResendCount: Int): String {
        return """{"notificationId": "${id.id}", "seenResendCount": $seenResendCount}"""
    }

    private fun body(vararg targets: String, reason: String = "customer request"): String {
        return """{"targets": [${targets.joinToString()}], "reason": "$reason"}"""
    }

    @TestConfiguration(proxyBeanMethods = false)
    class TestBeans {

        @Bean
        fun resendNotificationsUseCase(): RecordingResendNotificationsUseCase {
            return RecordingResendNotificationsUseCase()
        }
    }
}
