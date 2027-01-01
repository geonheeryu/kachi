package me.rgunny.kachi.notification.service.adapter.inbound.web.admin

import kotlin.test.assertEquals
import kotlin.test.assertTrue
import me.rgunny.kachi.notification.application.port.inbound.dlt.model.NotificationDltMessageSearchPage
import me.rgunny.kachi.notification.application.port.inbound.dlt.model.NotificationDltMessageSearchQuery
import me.rgunny.kachi.notification.application.port.inbound.dlt.model.NotificationDltMessageSummary
import me.rgunny.kachi.notification.application.port.outbound.dlt.model.NotificationDltMessageSearchCursor
import me.rgunny.kachi.notification.application.port.outbound.dlt.model.NotificationDltMessageSearchFilter
import me.rgunny.kachi.notification.domain.NotificationDltMessageId
import me.rgunny.kachi.notification.domain.NotificationDltMessageStatus
import me.rgunny.kachi.notification.service.adapter.inbound.web.ApiPaths
import me.rgunny.kachi.notification.service.fake.RecordingSearchNotificationDltMessagesUseCase
import me.rgunny.kachi.notification.service.fixture.NotificationServiceTestFixture.NOW
import me.rgunny.kachi.notification.service.support.AdminApiTestBase
import me.rgunny.kachi.notification.service.support.InvalidSearchCondition
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.EnumSource
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.TestConfiguration
import org.springframework.boot.webflux.test.autoconfigure.WebFluxTest
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Import
import org.springframework.http.HttpStatus
import tools.jackson.databind.JsonNode

@WebFluxTest(controllers = [NotificationDltMessageSearchController::class])
@Import(NotificationDltMessageSearchControllerTest.TestBeans::class)
@DisplayName("NotificationDltMessageSearchController")
class NotificationDltMessageSearchControllerTest : AdminApiTestBase() {

    @Autowired
    private lateinit var useCase: RecordingSearchNotificationDltMessagesUseCase

    @BeforeEach
    fun resetUseCase() = useCase.reset()

    @Test
    @DisplayName("고른 조건으로 DLT 메시지를 찾고 다음 페이지의 커서를 돌려준다")
    fun search() {
        val found = summary()
        useCase.page = NotificationDltMessageSearchPage(listOf(found), NotificationDltMessageSearchCursor(found.deadLetteredAt, found.messageId))

        val data = search(HttpStatus.OK, *PERIOD, "status" to "PENDING", "status" to "DISCARDED", "size" to "50")

        val row = data.get("messages").single()
        assertEquals(found.messageId.id.toString(), row.get("messageId").asString())
        assertEquals("PENDING", row.get("status").asString())
        assertEquals("notification.dispatch", row.get("originalTopic").asString())
        assertEquals("key-1", row.get("messageKey").asString())
        assertEquals("java.net.SocketTimeoutException", row.get("exceptionFqcn").asString())
        assertEquals("timeout", row.get("exceptionMessage").asString())
        assertEquals(NOW.toString(), row.get("deadLetteredAt").asString())
        assertTrue(data.get("nextCursor").isString)
        val filter = ALL.copy(statuses = setOf(NotificationDltMessageStatus.PENDING, NotificationDltMessageStatus.DISCARDED))
        assertEquals(listOf(NotificationDltMessageSearchQuery(filter, after = null, size = 50)), useCase.queries)
    }

    @Test
    @DisplayName("상태를 적지 않으면 모든 상태의 DLT 메시지를 찾는다")
    fun searchWithoutStatus() {
        val data = search(HttpStatus.OK, *PERIOD)

        assertTrue(data.get("messages").isEmpty)
        assertTrue(data.get("nextCursor").isNull)
        assertEquals(listOf(NotificationDltMessageSearchQuery(ALL, after = null, size = 20)), useCase.queries)
    }

    @Test
    @DisplayName("앞 응답의 커서를 넣으면 다음 DLT 메시지부터 찾는다")
    fun searchNextPage() {
        val next = NotificationDltMessageSearchCursor(NOW, NotificationDltMessageId.fromOriginalRecord("notification.dispatch", 0, 100))
        useCase.page = NotificationDltMessageSearchPage(messages = emptyList(), next = next)
        val nextCursor = search(HttpStatus.OK, *PERIOD).get("nextCursor").asString()

        search(HttpStatus.OK, *PERIOD, "cursor" to nextCursor)

        assertEquals(NotificationDltMessageSearchQuery(ALL, after = next, size = 20), useCase.queries.last())
    }

    @ParameterizedTest
    @EnumSource
    @DisplayName("DLT 목록의 틀린 조건은 400을 돌려준다")
    fun rejectInvalidCondition(condition: InvalidSearchCondition) {
        search(HttpStatus.BAD_REQUEST, *condition.parameters)

        assertEquals(emptyList(), useCase.queries)
    }

    @Test
    @DisplayName("사용자의 토큰으로는 DLT 메시지를 찾을 수 없다")
    fun rejectUser() {
        webTestClient.get()
            .uri("${ApiPaths.V1_ADMIN_NOTIFICATION_DLT_MESSAGES}?from=${PERIOD[0].second}&until=${PERIOD[1].second}")
            .headers { it.setBearerAuth(userToken()) }
            .exchange()
            .expectStatus().isForbidden

        assertEquals(emptyList(), useCase.queries)
    }

    private fun search(expected: HttpStatus, vararg parameters: Pair<String, String>): JsonNode {
        return get(ApiPaths.V1_ADMIN_NOTIFICATION_DLT_MESSAGES, expected, *parameters).path("data")
    }

    private fun summary(): NotificationDltMessageSummary {
        return NotificationDltMessageSummary(
            messageId = NotificationDltMessageId.fromOriginalRecord("notification.dispatch", 0, 100),
            status = NotificationDltMessageStatus.PENDING,
            originalTopic = "notification.dispatch",
            originalPartition = 0,
            originalOffset = 100,
            originalTimestamp = NOW.minusSeconds(1),
            dltTopic = "notification.dispatch.dlt",
            dltPartition = 0,
            dltOffset = 200,
            consumerGroup = "notification-worker",
            messageKey = "key-1",
            exceptionFqcn = "java.net.SocketTimeoutException",
            exceptionMessage = "timeout",
            deadLetteredAt = NOW,
            storedAt = NOW.plusSeconds(1),
            discardedAt = null,
            discardReason = null,
            reprocessedAt = null,
            reprocessReason = null,
        )
    }

    @TestConfiguration(proxyBeanMethods = false)
    class TestBeans {

        @Bean
        fun searchNotificationDltMessagesUseCase() = RecordingSearchNotificationDltMessagesUseCase()
    }

    private companion object {
        val PERIOD = arrayOf("from" to NOW.minusSeconds(3600).toString(), "until" to NOW.plusSeconds(3600).toString())
        val ALL = NotificationDltMessageSearchFilter(
            statuses = emptySet(),
            from = NOW.minusSeconds(3600),
            until = NOW.plusSeconds(3600),
        )
    }
}
