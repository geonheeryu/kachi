package me.rgunny.kachi.notification.service.adapter.inbound.web.admin

import kotlin.test.assertEquals
import kotlin.test.assertTrue
import me.rgunny.kachi.notification.application.port.inbound.admin.model.NotificationSummary
import me.rgunny.kachi.notification.application.port.inbound.search.model.NotificationSearchPage
import me.rgunny.kachi.notification.application.port.inbound.search.model.NotificationSearchQuery
import me.rgunny.kachi.notification.application.port.outbound.notification.model.NotificationSearchCursor
import me.rgunny.kachi.notification.application.port.outbound.notification.model.NotificationSearchFilter
import me.rgunny.kachi.notification.domain.NotificationChannel
import me.rgunny.kachi.notification.domain.NotificationId
import me.rgunny.kachi.notification.domain.NotificationStatus
import me.rgunny.kachi.notification.service.adapter.inbound.web.ApiPaths
import me.rgunny.kachi.notification.service.fake.RecordingSearchNotificationsUseCase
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

@WebFluxTest(controllers = [NotificationSearchController::class])
@Import(NotificationSearchControllerTest.TestBeans::class)
@DisplayName("NotificationSearchController")
class NotificationSearchControllerTest : AdminApiTestBase() {

    @Autowired
    private lateinit var useCase: RecordingSearchNotificationsUseCase

    @BeforeEach
    fun resetUseCase() = useCase.reset()

    @Test
    @DisplayName("고른 조건으로 알림을 찾고 다음 페이지의 커서를 돌려준다")
    fun search() {
        val found = summary()
        useCase.page = NotificationSearchPage(listOf(found), NotificationSearchCursor(found.requestedAt, found.notificationId))

        val data = search(
            HttpStatus.OK,
            *PERIOD,
            "status" to "DEAD",
            "status" to "OUTCOME_UNKNOWN",
            "channel" to "SLACK",
            "recipientId" to "user-1",
            "failureReason" to "status=404",
            "excludeResent" to "true",
            "size" to "50",
        )

        val notification = data.get("notifications").single()
        assertEquals(found.notificationId.id.toString(), notification.get("notificationId").asString())
        assertEquals("request-1", notification.get("requestId").asString())
        assertEquals("SLACK", notification.get("channel").asString())
        assertEquals("user-1", notification.get("recipientId").asString())
        assertEquals("DEAD", notification.get("status").asString())
        assertEquals("slack webhook permanent error. status=404", notification.get("failureReason").asString())
        assertEquals(2, notification.get("resendCount").asInt())
        assertEquals(NOW.toString(), notification.get("requestedAt").asString())
        assertTrue(data.get("nextCursor").isString)
        val filter = NotificationSearchFilter(
            statuses = setOf(NotificationStatus.DEAD, NotificationStatus.OUTCOME_UNKNOWN),
            channel = NotificationChannel.SLACK,
            recipientId = "user-1",
            failureReason = "status=404",
            excludeResent = true,
            from = NOW.minusSeconds(3600),
            until = NOW.plusSeconds(3600),
        )
        assertEquals(listOf(NotificationSearchQuery(filter, after = null, size = 50)), useCase.queries)
    }

    @Test
    @DisplayName("상태와 채널을 적지 않으면 모든 상태와 채널에서 찾는다")
    fun searchWithoutConditions() {
        val data = search(HttpStatus.OK, *PERIOD)

        assertTrue(data.get("notifications").isEmpty)
        assertTrue(data.get("nextCursor").isNull)
        assertEquals(listOf(NotificationSearchQuery(ALL, after = null, size = 20)), useCase.queries)
    }

    @Test
    @DisplayName("앞 응답의 커서를 넣으면 다음 알림부터 찾는다")
    fun searchNextPage() {
        val next = NotificationSearchCursor(NOW, NotificationId.newId())
        useCase.page = NotificationSearchPage(notifications = emptyList(), next = next)
        val nextCursor = search(HttpStatus.OK, *PERIOD).get("nextCursor").asString()

        search(HttpStatus.OK, *PERIOD, "cursor" to nextCursor)

        assertEquals(NotificationSearchQuery(ALL, after = next, size = 20), useCase.queries.last())
    }

    @ParameterizedTest
    @ValueSource(strings = ["from", "until"])
    @DisplayName("기간을 빠뜨리면 400을 돌려준다")
    fun rejectMissingPeriod(missing: String) {
        search(HttpStatus.BAD_REQUEST, *PERIOD.filter { it.first != missing }.toTypedArray())

        assertEquals(emptyList(), useCase.queries)
    }

    @ParameterizedTest
    @ValueSource(strings = ["status", "channel", "recipientId", "failureReason", "excludeResent", "cursor", "size"])
    @DisplayName("값이 빈 조건은 400을 돌려준다")
    fun rejectBlankCondition(name: String) {
        for (blank in listOf("", " ")) {
            search(HttpStatus.BAD_REQUEST, *PERIOD, name to blank)
        }

        assertEquals(emptyList(), useCase.queries)
    }

    @ParameterizedTest
    @ValueSource(strings = ["DEAD,", ",", "DEAD,,SENT", "DEAD, ", "DEAD,\u0001", "\u0001"])
    @DisplayName("쉼표로 나눈 상태 가운데 빈 값이 있으면 400을 돌려준다")
    fun rejectBlankStatusElement(status: String) {
        search(HttpStatus.BAD_REQUEST, *PERIOD, "status" to status)

        assertEquals(emptyList(), useCase.queries)
    }

    @Test
    @DisplayName("상태가 아닌 조건을 여러 번 적으면 400을 돌려준다")
    fun rejectRepeatedCondition() {
        search(HttpStatus.BAD_REQUEST, *PERIOD, "channel" to "SLACK", "channel" to "TELEGRAM")

        assertEquals(emptyList(), useCase.queries)
    }

    @Test
    @DisplayName("빈 수신자와 긴 사유와 담을 수 없는 시각은 400을 돌려준다")
    fun rejectInvalidCondition() {
        search(HttpStatus.BAD_REQUEST, *PERIOD, "recipientId" to " ")
        search(HttpStatus.BAD_REQUEST, *PERIOD, "failureReason" to "a".repeat(201))
        search(HttpStatus.BAD_REQUEST, "from" to "-999999999-01-01T00:00:00Z", PERIOD.last())
        assertEquals(emptyList(), useCase.queries)

        search(HttpStatus.OK, *PERIOD, "failureReason" to "a".repeat(200))
        assertEquals(1, useCase.queries.size)
    }

    @ParameterizedTest
    @ValueSource(strings = ["cursor=unknown", "size=0", "size=101", "size=many", "status=UNKNOWN", "channel=UNKNOWN"])
    @DisplayName("틀린 커서와 건수는 400을 돌려준다")
    fun rejectInvalidParameter(parameter: String) {
        val (name, value) = parameter.split('=')

        search(HttpStatus.BAD_REQUEST, *PERIOD, name to value)

        assertEquals(emptyList(), useCase.queries)
    }

    @Test
    @DisplayName("요청 식별자로 한 건을 찾는다")
    fun findByRequestId() {
        val found = summary()
        useCase.found = found

        val data = search(HttpStatus.OK, "requestId" to "request-1")

        assertEquals(found.notificationId.id.toString(), data.get("notifications").single().get("notificationId").asString())
        assertTrue(data.get("nextCursor").isNull)
        assertEquals(listOf("request-1"), useCase.requestIds)
        assertEquals(emptyList(), useCase.queries)
    }

    @Test
    @DisplayName("요청 식별자에 맞는 알림이 없으면 빈 목록을 돌려준다")
    fun findUnknownRequestId() {
        assertTrue(search(HttpStatus.OK, "requestId" to "request-unknown").get("notifications").isEmpty)
    }

    @ParameterizedTest
    @ValueSource(
        strings = [
            "from=2026-07-13T00:00:00Z", "until=2026-07-13T00:00:00Z", "status=DEAD", "channel=SLACK",
            "recipientId=user-1", "failureReason=timeout", "excludeResent=false", "cursor=unknown", "size=20",
        ]
    )
    @DisplayName("요청 식별자를 다른 조건과 함께 받으면 400을 돌려준다")
    fun rejectRequestIdWithOtherCondition(parameter: String) {
        val (name, value) = parameter.split('=')

        search(HttpStatus.BAD_REQUEST, "requestId" to "request-1", name to value)

        assertEquals(emptyList(), useCase.requestIds)
        assertEquals(emptyList(), useCase.queries)
    }

    @Test
    @DisplayName("비었거나 여러 번 적은 요청 식별자는 400을 돌려준다")
    fun rejectInvalidRequestId() {
        search(HttpStatus.BAD_REQUEST, "requestId" to "")
        search(HttpStatus.BAD_REQUEST, "requestId" to "request-1", "requestId" to "request-2")

        assertEquals(emptyList(), useCase.requestIds)
    }

    @Test
    @DisplayName("사용자의 토큰으로는 알림을 찾을 수 없다")
    fun rejectUser() {
        webTestClient.get()
            .uri("${ApiPaths.V1_ADMIN_NOTIFICATIONS}?requestId=request-1")
            .headers { it.setBearerAuth(userToken()) }
            .exchange()
            .expectStatus().isForbidden

        assertEquals(emptyList(), useCase.requestIds)
    }

    private fun search(expected: HttpStatus, vararg parameters: Pair<String, String>): JsonNode {
        return get(ApiPaths.V1_ADMIN_NOTIFICATIONS, expected, *parameters).path("data")
    }

    private fun summary(): NotificationSummary {
        return NotificationSummary(
            notificationId = NotificationId.newId(),
            requestId = "request-1",
            requester = "notification-routing",
            channel = NotificationChannel.SLACK,
            recipientId = "user-1",
            status = NotificationStatus.DEAD,
            failureReason = "slack webhook permanent error. status=404",
            dispatchAttempts = 3,
            resendCount = 2,
            requestedAt = NOW,
            updatedAt = NOW,
            lastTransitionAt = NOW,
        )
    }

    @TestConfiguration(proxyBeanMethods = false)
    class TestBeans {

        @Bean
        fun searchNotificationsUseCase() = RecordingSearchNotificationsUseCase()
    }

    private companion object {
        val PERIOD = arrayOf("from" to NOW.minusSeconds(3600).toString(), "until" to NOW.plusSeconds(3600).toString())
        val ALL = NotificationSearchFilter(
            statuses = emptySet(),
            channel = null,
            recipientId = null,
            failureReason = null,
            excludeResent = false,
            from = NOW.minusSeconds(3600),
            until = NOW.plusSeconds(3600),
        )
    }
}
