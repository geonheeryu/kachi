package me.rgunny.kachi.notification.service.adapter.inbound.web.admin

import kotlinx.coroutines.runBlocking
import me.rgunny.kachi.notification.application.port.inbound.admin.model.NotificationHistoryQuery
import me.rgunny.kachi.notification.application.port.inbound.admin.model.NotificationHistoryResult
import me.rgunny.kachi.notification.application.port.inbound.admin.model.NotificationHistorySummary
import me.rgunny.kachi.notification.application.port.inbound.admin.NotificationAdminUseCase
import me.rgunny.kachi.notification.domain.NotificationHistoryId
import me.rgunny.kachi.notification.domain.NotificationId
import me.rgunny.kachi.notification.domain.NotificationStatus
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import java.time.Instant
import kotlin.test.assertEquals
import kotlin.test.assertNotNull

@DisplayName("NotificationAdminController")
class NotificationAdminControllerTest {

    private val useCase = CapturingNotificationAdminUseCase()
    private val controller = NotificationAdminController(useCase)

    @Test
    @DisplayName("notification 상태 전이 history를 조회한다")
    fun findHistories() = runBlocking {
        val response = controller.findHistories(useCase.notificationId.id, limit = 30)

        assertEquals(useCase.notificationId, useCase.lastHistoryQuery?.notificationId)
        assertEquals(30, useCase.lastHistoryQuery?.batchSize)
        val body = assertNotNull(response.body)
        val data = assertNotNull(body.data)
        assertEquals(1, data.histories.size)
        assertEquals(NotificationStatus.FAILED.name, data.histories.single().fromStatus)
        assertEquals(NotificationStatus.DEAD.name, data.histories.single().toStatus)
    }

    private class CapturingNotificationAdminUseCase : NotificationAdminUseCase {
        val now: Instant = Instant.parse("2026-07-13T00:00:00Z")
        val notificationId: NotificationId = NotificationId.newId()
        var lastHistoryQuery: NotificationHistoryQuery? = null
            private set

        override suspend fun findHistories(query: NotificationHistoryQuery): NotificationHistoryResult {
            lastHistoryQuery = query
            return NotificationHistoryResult(
                histories = listOf(
                    NotificationHistorySummary(
                        historyId = NotificationHistoryId.newId(),
                        notificationId = notificationId,
                        fromStatus = NotificationStatus.FAILED,
                        toStatus = NotificationStatus.DEAD,
                        reason = "retry exhausted",
                        createdAt = now,
                    )
                )
            )
        }
    }
}
