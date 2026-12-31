package me.rgunny.kachi.notification.service.adapter.inbound.web.admin

import java.util.UUID
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import me.rgunny.kachi.notification.application.port.inbound.operation.model.NotificationOperationPage
import me.rgunny.kachi.notification.application.port.inbound.operation.model.NotificationOperationQuery
import me.rgunny.kachi.notification.application.port.inbound.operation.model.NotificationOperationSummary
import me.rgunny.kachi.notification.application.port.outbound.operation.model.NotificationOperationCursor
import me.rgunny.kachi.notification.application.port.outbound.operation.model.NotificationOperationFilter
import me.rgunny.kachi.notification.domain.NotificationId
import me.rgunny.kachi.notification.domain.NotificationOperationId
import me.rgunny.kachi.notification.domain.NotificationOperationType
import me.rgunny.kachi.notification.service.adapter.inbound.web.ApiPaths
import me.rgunny.kachi.notification.service.fake.RecordingListNotificationOperationsUseCase
import me.rgunny.kachi.notification.service.fixture.NotificationServiceTestFixture.ADMIN_ID
import me.rgunny.kachi.notification.service.fixture.NotificationServiceTestFixture.NOW
import me.rgunny.kachi.notification.service.support.AdminApiTestBase
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.ValueSource
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.TestConfiguration
import org.springframework.boot.webflux.test.autoconfigure.WebFluxTest
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Import
import org.springframework.http.HttpStatus
import tools.jackson.databind.JsonNode

@WebFluxTest(controllers = [NotificationOperationController::class])
@Import(NotificationOperationControllerTest.TestBeans::class)
@DisplayName("NotificationOperationController")
class NotificationOperationControllerTest : AdminApiTestBase() {

    @Autowired
    private lateinit var useCase: RecordingListNotificationOperationsUseCase

    @BeforeEach
    fun resetUseCase() = useCase.reset()

    @Test
    @DisplayName("조작 기록을 종류와 기간으로 걸러 최근 순으로 돌려준다")
    fun list() {
        val recent = resendSummary()
        val older = resendSummary().copy(operatedAt = NOW.minusSeconds(60))
        useCase.page = NotificationOperationPage(listOf(recent, older), next = null)

        val data = list(HttpStatus.OK, "from" to FROM, "until" to UNTIL, "type" to "RESEND").get("data")

        val operations = data.get("operations").toList()
        assertEquals(listOf(recent, older).map { it.operationId.id.toString() }, operations.map { it.get("operationId").asString() })
        val first = operations.first()
        assertEquals("RESEND", first.get("type").asString())
        assertEquals(recent.targetId.toString(), first.get("targetId").asString())
        assertEquals(ADMIN_ID.toString(), first.get("adminId").asString())
        assertEquals("customer request", first.get("reason").asString())
        assertEquals("SENT", first.get("fromStatus").asString())
        assertEquals("SENT", first.get("toStatus").asString())
        assertEquals(recent.createdNotificationId?.id.toString(), first.get("createdNotificationId").asString())
        assertEquals(NOW.toString(), first.get("operatedAt").asString())
        assertTrue(data.get("nextCursor").isNull)
        assertEquals(listOf(query(NotificationOperationType.RESEND, after = null, size = 20)), useCase.queries)
    }

    @Test
    @DisplayName("nextCursor를 이어 넣으면 다음 기록부터 돌려준다")
    fun listNextPage() {
        val next = NotificationOperationCursor(NOW, NotificationOperationId.newId())
        useCase.page = NotificationOperationPage(operations = emptyList(), next = next)
        val nextCursor = list(HttpStatus.OK, "from" to FROM, "until" to UNTIL).get("data").get("nextCursor").asString()

        list(HttpStatus.OK, "from" to FROM, "until" to UNTIL, "size" to "1", "cursor" to nextCursor)

        assertEquals(query(type = null, after = next, size = 1), useCase.queries.last())
    }

    @Test
    @DisplayName("재발송이 아닌 기록의 새 알림은 null로 돌려준다")
    fun listOperationWithoutCreatedNotification() {
        val discard = resendSummary().copy(type = NotificationOperationType.DLT_DISCARD, createdNotificationId = null)
        useCase.page = NotificationOperationPage(listOf(discard), next = null)

        val data = list(HttpStatus.OK, "from" to FROM, "until" to UNTIL).get("data")

        assertTrue(data.get("operations").single().get("createdNotificationId").isNull)
    }

    @ParameterizedTest
    @ValueSource(strings = ["from", "until"])
    @DisplayName("기간이 없으면 조작 기록을 조회하지 않는다")
    fun rejectMissingPeriod(missing: String) {
        val period = listOf("from" to FROM, "until" to UNTIL).filter { it.first != missing }

        list(HttpStatus.BAD_REQUEST, *period.toTypedArray())

        assertEquals(emptyList(), useCase.queries)
    }

    @ParameterizedTest
    @ValueSource(longs = [0, 1])
    @DisplayName("기간의 시작이 끝보다 늦거나 같으면 조작 기록을 조회하지 않는다")
    fun rejectReversedPeriod(secondsBeforeFrom: Long) {
        val until = NOW.minusSeconds(3600 + secondsBeforeFrom).toString()

        list(HttpStatus.BAD_REQUEST, "from" to FROM, "until" to until)

        assertEquals(emptyList(), useCase.queries)
    }

    @Test
    @DisplayName("저장할 수 없는 범위의 시각은 조회하지 않고 거부한다")
    fun rejectTimeOutOfRange() {
        list(HttpStatus.BAD_REQUEST, "from" to "-999999999-01-01T00:00:00Z", "until" to UNTIL)

        assertEquals(emptyList(), useCase.queries)
    }

    @Test
    @DisplayName("틀린 cursor를 거부한다")
    fun rejectInvalidCursor() {
        list(HttpStatus.BAD_REQUEST, "from" to FROM, "until" to UNTIL, "cursor" to "unknown")

        assertEquals(emptyList(), useCase.queries)
    }

    @ParameterizedTest
    @ValueSource(strings = ["size=0", "size=101", "type=UNKNOWN"])
    @DisplayName("크기나 종류가 틀리면 조회하지 않고 거부한다")
    fun rejectInvalidParameter(parameter: String) {
        val (name, value) = parameter.split('=')

        list(HttpStatus.BAD_REQUEST, "from" to FROM, "until" to UNTIL, name to value)

        assertEquals(emptyList(), useCase.queries)
    }

    @Test
    @DisplayName("사용자의 토큰으로는 조작 기록을 조회할 수 없다")
    fun rejectUser() {
        webTestClient.get()
            .uri("${ApiPaths.V1_ADMIN_NOTIFICATION_OPERATIONS}?from=$FROM&until=$UNTIL")
            .headers { it.setBearerAuth(userToken()) }
            .exchange()
            .expectStatus().isForbidden

        assertEquals(emptyList(), useCase.queries)
    }

    private fun list(expected: HttpStatus, vararg parameters: Pair<String, String>): JsonNode {
        return get(ApiPaths.V1_ADMIN_NOTIFICATION_OPERATIONS, expected, *parameters)
    }

    private fun query(
        type: NotificationOperationType?,
        after: NotificationOperationCursor?,
        size: Int,
    ): NotificationOperationQuery {
        return NotificationOperationQuery(
            NotificationOperationFilter(type, NOW.minusSeconds(3600), NOW.plusSeconds(3600)),
            after,
            size,
        )
    }

    private fun resendSummary(): NotificationOperationSummary {
        return NotificationOperationSummary(
            operationId = NotificationOperationId.newId(),
            type = NotificationOperationType.RESEND,
            targetId = UUID.randomUUID(),
            adminId = ADMIN_ID,
            reason = "customer request",
            fromStatus = "SENT",
            toStatus = "SENT",
            createdNotificationId = NotificationId.newId(),
            operatedAt = NOW,
        )
    }

    @TestConfiguration(proxyBeanMethods = false)
    class TestBeans {

        @Bean
        fun listNotificationOperationsUseCase() = RecordingListNotificationOperationsUseCase()
    }

    private companion object {
        val FROM = NOW.minusSeconds(3600).toString()
        val UNTIL = NOW.plusSeconds(3600).toString()
    }
}
