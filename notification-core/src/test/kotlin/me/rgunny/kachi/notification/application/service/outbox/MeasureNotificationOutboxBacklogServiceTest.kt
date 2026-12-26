package me.rgunny.kachi.notification.application.service.outbox

import java.time.Duration
import java.time.Instant
import kotlin.test.assertEquals
import me.rgunny.kachi.notification.application.port.inbound.outbox.model.NotificationOutboxBacklog
import me.rgunny.kachi.notification.application.service.runSuspend
import me.rgunny.kachi.notification.domain.NotificationId
import me.rgunny.kachi.notification.domain.NotificationOutbox
import me.rgunny.kachi.notification.domain.NotificationOutboxId
import me.rgunny.kachi.notification.domain.NotificationOutboxStatus
import me.rgunny.kachi.notification.domain.NotificationStatus
import me.rgunny.kachi.notification.fake.FakeOutboxPersistencePort
import me.rgunny.kachi.notification.fixture.NotificationTestFixture.CLOCK
import me.rgunny.kachi.notification.fixture.NotificationTestFixture.DISPATCH_TOPIC
import me.rgunny.kachi.notification.fixture.NotificationTestFixture.NOW
import me.rgunny.kachi.notification.fixture.NotificationTestFixture.RECIPIENT_ID
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.EnumSource

@DisplayName("MeasureNotificationOutboxBacklogService")
class MeasureNotificationOutboxBacklogServiceTest {

    private val persistence = FakeOutboxPersistencePort()
    private val service = MeasureNotificationOutboxBacklogService(persistence, CLOCK)

    @Test
    @DisplayName("밀린 행이 없으면 시각은 null이고 수는 0이다")
    fun measureNothing() = runSuspend {
        assertEquals(
            NotificationOutboxBacklog(measuredAt = NOW, oldestPendingAt = null, deadCount = 0),
            service.measure(),
        )
    }

    @Test
    @DisplayName("재시도 시각을 기다리는 행도 만든 시각부터 밀린 것으로 본다")
    fun includeRowWaitingForRetry() = runSuspend {
        val createdAt = NOW.minus(Duration.ofMinutes(20))
        store(NotificationOutboxStatus.PENDING, createdAt, nextRetryAt = NOW.plusSeconds(60))

        assertEquals(createdAt, service.measure().oldestPendingAt)
    }

    @Test
    @DisplayName("claim한 채 멈춘 행이 가장 오래됐으면 그 행의 생성 시각이다")
    fun includeClaimedRow() = runSuspend {
        val createdAt = NOW.minus(Duration.ofHours(1))
        store(NotificationOutboxStatus.PENDING, NOW.minus(Duration.ofMinutes(20)))
        store(NotificationOutboxStatus.PUBLISHING, createdAt)

        assertEquals(createdAt, service.measure().oldestPendingAt)
    }

    @Test
    @DisplayName("발행한 행과 DEAD 행은 기다린 시간에서 빼고 DEAD 행의 수를 센다")
    fun countDeadRows() = runSuspend {
        store(NotificationOutboxStatus.PUBLISHED, NOW.minus(Duration.ofDays(1)))
        store(NotificationOutboxStatus.DEAD, NOW.minus(Duration.ofHours(3)))
        store(NotificationOutboxStatus.DEAD, NOW.minus(Duration.ofHours(2)))

        assertEquals(
            NotificationOutboxBacklog(measuredAt = NOW, oldestPendingAt = null, deadCount = 2),
            service.measure(),
        )
    }

    @ParameterizedTest
    @EnumSource(NotificationStatus::class)
    @DisplayName("알림을 다시 발행할 수 있는 DEAD 행만 센다")
    fun countOnlyRecoverableDeadRow(notificationStatus: NotificationStatus) = runSuspend {
        store(NotificationOutboxStatus.DEAD, NOW, notificationStatus = notificationStatus)

        val recoverable = setOf(NotificationStatus.REQUESTED, NotificationStatus.RETRY_WAIT, NotificationStatus.DEAD)
        assertEquals(if (notificationStatus in recoverable) 1 else 0, service.measure().deadCount)
    }

    private fun store(
        status: NotificationOutboxStatus,
        createdAt: Instant,
        nextRetryAt: Instant = createdAt,
        notificationStatus: NotificationStatus = NotificationStatus.REQUESTED,
    ) {
        val claimed = status == NotificationOutboxStatus.PUBLISHING
        val notificationId = NotificationId.newId()
        persistence.putNotificationStatus(notificationId, notificationStatus)
        persistence.replaceStored(
            NotificationOutbox.restore(
                id = NotificationOutboxId.newId(),
                notificationId = notificationId,
                topic = DISPATCH_TOPIC,
                partitionKey = RECIPIENT_ID,
                eventPayload = "payload",
                createdAt = createdAt,
                outboxStatus = status,
                retryCount = 0,
                nextRetryAt = nextRetryAt,
                lastError = null,
                publishedAt = NOW.takeIf { status == NotificationOutboxStatus.PUBLISHED },
                claimedAt = createdAt.takeIf { claimed },
                claimedBy = "publisher-1".takeIf { claimed },
            )
        )
    }
}
