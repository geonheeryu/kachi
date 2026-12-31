package me.rgunny.kachi.notification.service.adapter.inbound.web.admin

import kotlinx.coroutines.runBlocking
import me.rgunny.kachi.notification.domain.NotificationOutboxStatus
import me.rgunny.kachi.notification.service.fake.RecordingNotificationOutboxAdminUseCase
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull

@DisplayName("NotificationOutboxAdminController")
class NotificationOutboxAdminControllerTest {

    private val useCase = RecordingNotificationOutboxAdminUseCase()
    private val controller = NotificationOutboxAdminController(useCase)

    @Test
    @DisplayName("DEAD outbox 목록을 조회한다")
    fun findDead() = runBlocking {
        val response = controller.findDead(limit = 20)

        assertEquals(20, useCase.lastQuery?.batchSize)
        val body = assertNotNull(response.body)
        val data = assertNotNull(body.data)
        assertEquals(true, body.success)
        assertEquals(1, data.outboxes.size)
        assertEquals(NotificationOutboxStatus.DEAD.name, data.outboxes.first().status)
    }
}
