package me.rgunny.kachi.notification.service.adapter.inbound.web.admin

import kotlin.test.assertEquals
import kotlin.test.assertTrue
import me.rgunny.kachi.notification.application.port.inbound.outbox.model.NotificationOutboxSearchPage
import me.rgunny.kachi.notification.application.port.inbound.outbox.model.NotificationOutboxSearchQuery
import me.rgunny.kachi.notification.application.port.inbound.outbox.model.NotificationOutboxSummary
import me.rgunny.kachi.notification.application.port.outbound.outbox.model.NotificationOutboxSearchCursor
import me.rgunny.kachi.notification.application.port.outbound.outbox.model.NotificationOutboxSearchFilter
import me.rgunny.kachi.notification.domain.NotificationId
import me.rgunny.kachi.notification.domain.NotificationOutboxId
import me.rgunny.kachi.notification.domain.NotificationOutboxStatus
import me.rgunny.kachi.notification.service.adapter.inbound.web.ApiPaths
import me.rgunny.kachi.notification.service.fake.RecordingSearchNotificationOutboxesUseCase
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

@WebFluxTest(controllers = [NotificationOutboxSearchController::class])
@Import(NotificationOutboxSearchControllerTest.TestBeans::class)
@DisplayName("NotificationOutboxSearchController")
class NotificationOutboxSearchControllerTest : AdminApiTestBase() {

    @Autowired
    private lateinit var useCase: RecordingSearchNotificationOutboxesUseCase

    @BeforeEach
    fun resetUseCase() = useCase.reset()

    @Test
    @DisplayName("고른 조건으로 outbox를 찾고 다음 페이지의 커서를 돌려준다")
    fun search() {
        val found = summary()
        useCase.page = NotificationOutboxSearchPage(listOf(found), NotificationOutboxSearchCursor(found.createdAt, found.outboxId))

        val data = search(HttpStatus.OK, *PERIOD, "status" to "DEAD", "status" to "PUBLISHED", "size" to "50")

        val row = data.get("outboxes").single()
        assertEquals(found.outboxId.id.toString(), row.get("outboxId").asString())
        assertEquals(found.notificationId.id.toString(), row.get("notificationId").asString())
        assertEquals("DEAD", row.get("status").asString())
        assertEquals(5, row.get("retryCount").asInt())
        assertEquals("broker down", row.get("lastError").asString())
        assertEquals(NOW.toString(), row.get("createdAt").asString())
        assertTrue(data.get("nextCursor").isString)
        val filter = ALL.copy(statuses = setOf(NotificationOutboxStatus.DEAD, NotificationOutboxStatus.PUBLISHED))
        assertEquals(listOf(NotificationOutboxSearchQuery(filter, after = null, size = 50)), useCase.queries)
    }

    @Test
    @DisplayName("상태를 적지 않으면 모든 상태의 outbox를 찾는다")
    fun searchWithoutStatus() {
        val data = search(HttpStatus.OK, *PERIOD)

        assertTrue(data.get("outboxes").isEmpty)
        assertTrue(data.get("nextCursor").isNull)
        assertEquals(listOf(NotificationOutboxSearchQuery(ALL, after = null, size = 20)), useCase.queries)
    }

    @Test
    @DisplayName("앞 응답의 커서를 넣으면 다음 outbox부터 찾는다")
    fun searchNextPage() {
        val next = NotificationOutboxSearchCursor(NOW, NotificationOutboxId.newId())
        useCase.page = NotificationOutboxSearchPage(outboxes = emptyList(), next = next)
        val nextCursor = search(HttpStatus.OK, *PERIOD).get("nextCursor").asString()

        search(HttpStatus.OK, *PERIOD, "cursor" to nextCursor)

        assertEquals(NotificationOutboxSearchQuery(ALL, after = next, size = 20), useCase.queries.last())
    }

    @ParameterizedTest
    @EnumSource
    @DisplayName("outbox 목록의 틀린 조건은 400을 돌려준다")
    fun rejectInvalidCondition(condition: InvalidSearchCondition) {
        search(HttpStatus.BAD_REQUEST, *condition.parameters)

        assertEquals(emptyList(), useCase.queries)
    }

    @Test
    @DisplayName("사용자의 토큰으로는 outbox를 찾을 수 없다")
    fun rejectUser() {
        webTestClient.get()
            .uri("${ApiPaths.V1_ADMIN_NOTIFICATION_OUTBOXES}?from=${PERIOD[0].second}&until=${PERIOD[1].second}")
            .headers { it.setBearerAuth(userToken()) }
            .exchange()
            .expectStatus().isForbidden

        assertEquals(emptyList(), useCase.queries)
    }

    private fun search(expected: HttpStatus, vararg parameters: Pair<String, String>): JsonNode {
        return get(ApiPaths.V1_ADMIN_NOTIFICATION_OUTBOXES, expected, *parameters).path("data")
    }

    private fun summary(): NotificationOutboxSummary {
        return NotificationOutboxSummary(
            outboxId = NotificationOutboxId.newId(),
            notificationId = NotificationId.newId(),
            topic = "notification.dispatch",
            partitionKey = "user-1",
            status = NotificationOutboxStatus.DEAD,
            retryCount = 5,
            nextRetryAt = NOW.plusSeconds(60),
            lastError = "broker down",
            createdAt = NOW,
            publishedAt = null,
        )
    }

    @TestConfiguration(proxyBeanMethods = false)
    class TestBeans {

        @Bean
        fun searchNotificationOutboxesUseCase() = RecordingSearchNotificationOutboxesUseCase()
    }

    private companion object {
        val PERIOD = arrayOf("from" to NOW.minusSeconds(3600).toString(), "until" to NOW.plusSeconds(3600).toString())
        val ALL = NotificationOutboxSearchFilter(
            statuses = emptySet(),
            from = NOW.minusSeconds(3600),
            until = NOW.plusSeconds(3600),
        )
    }
}
