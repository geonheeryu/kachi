package me.rgunny.kachi.notification.application.service.operation

import java.util.UUID
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import me.rgunny.kachi.notification.application.port.inbound.operation.model.NotificationOperationQuery
import me.rgunny.kachi.notification.application.port.inbound.operation.model.NotificationOperationSummary
import me.rgunny.kachi.notification.application.port.outbound.operation.model.NotificationOperationCursor
import me.rgunny.kachi.notification.application.port.outbound.operation.model.NotificationOperationFilter
import me.rgunny.kachi.notification.application.service.runSuspend
import me.rgunny.kachi.notification.domain.NotificationId
import me.rgunny.kachi.notification.domain.NotificationOperation
import me.rgunny.kachi.notification.domain.NotificationOperationId
import me.rgunny.kachi.notification.domain.NotificationOperationType
import me.rgunny.kachi.notification.fake.FakeNotificationOperationPersistencePort
import me.rgunny.kachi.notification.fixture.NotificationTestFixture.ADMIN_ID
import me.rgunny.kachi.notification.fixture.NotificationTestFixture.NOW
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test

@DisplayName("ListNotificationOperationsService 단위 테스트")
class ListNotificationOperationsServiceTest {

    private val operations = (0L..4L).map(::resendOperation)
    private val service = ListNotificationOperationsService(FakeNotificationOperationPersistencePort(operations))

    @Test
    @DisplayName("다음 기록이 있으면 이어 읽을 위치를 돌려준다")
    fun listUntilLastPage() = runSuspend {
        val first = service.list(query(size = 2))
        val second = service.list(query(after = first.next, size = 2))
        val last = service.list(query(after = second.next, size = 2))

        assertEquals(NotificationOperationCursor(operations[1].operatedAt, operations[1].id), first.next)
        assertEquals(
            operations.map { it.id },
            listOf(first, second, last).flatMap { page -> page.operations.map { it.operationId } },
        )
    }

    @Test
    @DisplayName("남은 기록이 페이지 크기와 같으면 이어 읽을 위치가 없다")
    fun listExactSize() = runSuspend {
        val page = service.list(query(size = 5))

        assertEquals(5, page.operations.size)
        assertNull(page.next)
    }

    @Test
    @DisplayName("고른 종류와 기간의 기록만 조회한다")
    fun filter() = runSuspend {
        val discards = NotificationOperationFilter(NotificationOperationType.DLT_DISCARD, FROM, UNTIL)
        val recent = NotificationOperationFilter(NotificationOperationType.RESEND, NOW.minusSeconds(1), UNTIL)

        assertEquals(emptyList(), service.list(NotificationOperationQuery(discards, after = null, size = 5)).operations)
        assertEquals(
            operations.take(2).map { it.id },
            service.list(NotificationOperationQuery(recent, after = null, size = 5)).operations.map { it.operationId },
        )
    }

    @Test
    @DisplayName("기록의 값을 모두 옮긴다")
    fun mapToSummary() = runSuspend {
        val operation = operations.first()

        assertEquals(
            NotificationOperationSummary(
                operationId = operation.id,
                type = NotificationOperationType.RESEND,
                targetId = operation.targetId,
                adminId = ADMIN_ID,
                reason = "customer request",
                fromStatus = "SENT",
                toStatus = "SENT",
                createdNotificationId = operation.createdNotificationId,
                operatedAt = NOW,
            ),
            service.list(query(size = 1)).operations.single(),
        )
    }

    @Test
    @DisplayName("한 번에 읽는 건수가 1에서 100 사이가 아니면 거부한다")
    fun rejectSizeOutOfRange() {
        for (size in listOf(0, 101)) {
            assertFailsWith<IllegalArgumentException> { query(size = size) }
        }
    }

    private fun query(after: NotificationOperationCursor? = null, size: Int): NotificationOperationQuery {
        return NotificationOperationQuery(NotificationOperationFilter(type = null, FROM, UNTIL), after, size)
    }

    private fun resendOperation(secondsAgo: Long): NotificationOperation {
        return NotificationOperation.restore(
            id = NotificationOperationId.newId(),
            type = NotificationOperationType.RESEND,
            targetId = UUID.randomUUID(),
            adminId = ADMIN_ID,
            reason = "customer request",
            fromStatus = "SENT",
            toStatus = "SENT",
            createdNotificationId = NotificationId.newId(),
            operatedAt = NOW.minusSeconds(secondsAgo),
        )
    }

    private companion object {
        val FROM = NOW.minusSeconds(3600)
        val UNTIL = NOW.plusSeconds(1)
    }
}
