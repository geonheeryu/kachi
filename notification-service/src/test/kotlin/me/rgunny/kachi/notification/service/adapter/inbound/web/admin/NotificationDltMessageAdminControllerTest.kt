package me.rgunny.kachi.notification.service.adapter.inbound.web.admin

import kotlinx.coroutines.runBlocking
import me.rgunny.kachi.notification.domain.NotificationDltMessageStatus
import me.rgunny.kachi.notification.service.fake.RecordingNotificationDltMessageAdminUseCase
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull

@DisplayName("NotificationDltMessageAdminController")
class NotificationDltMessageAdminControllerTest {

    private val useCase = RecordingNotificationDltMessageAdminUseCase()
    private val controller = NotificationDltMessageAdminController(useCase)

    @Test
    @DisplayName("DLT 메시지 목록을 조회한다")
    fun find() = runBlocking {
        val response = controller.find(
            status = NotificationDltMessageStatus.PENDING,
            limit = 20,
        )

        assertEquals(NotificationDltMessageStatus.PENDING, useCase.lastQuery?.status)
        assertEquals(20, useCase.lastQuery?.batchSize)
        val body = assertNotNull(response.body)
        val data = assertNotNull(body.data)
        assertEquals(true, body.success)
        assertEquals(1, data.messages.size)
        assertEquals(NotificationDltMessageStatus.PENDING.name, data.messages.single().status)
        assertEquals("java.net.SocketTimeoutException", data.messages.single().exceptionFqcn)
    }

    @Test
    @DisplayName("DLT 메시지 상세를 조회한다")
    fun get() = runBlocking {
        val response = controller.get(useCase.messageId.id)

        assertEquals(useCase.messageId, useCase.lastMessageId)
        val body = assertNotNull(response.body)
        val data = assertNotNull(body.data)
        assertEquals(NotificationDltMessageStatus.PENDING.name, data.status)
        assertEquals("""{"notificationId":"n1"}""", data.payload)
    }
}
