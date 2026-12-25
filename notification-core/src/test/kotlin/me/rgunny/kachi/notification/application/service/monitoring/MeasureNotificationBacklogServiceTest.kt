package me.rgunny.kachi.notification.application.service.monitoring

import kotlin.test.assertEquals
import me.rgunny.kachi.notification.application.port.inbound.monitoring.model.NotificationStatusBacklog
import me.rgunny.kachi.notification.application.service.runSuspend
import me.rgunny.kachi.notification.domain.NotificationStatus
import me.rgunny.kachi.notification.fake.FakeNotificationBacklogPersistencePort
import me.rgunny.kachi.notification.fixture.NotificationTestFixture.CLOCK
import me.rgunny.kachi.notification.fixture.NotificationTestFixture.NOW
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test

@DisplayName("MeasureNotificationBacklogService")
class MeasureNotificationBacklogServiceTest {

    private val persistence = FakeNotificationBacklogPersistencePort()
    private val service = MeasureNotificationBacklogService(persistence, CLOCK)

    @Test
    @DisplayName("밀린 알림이 없어도 발송이 끝나지 않은 세 상태를 0으로 낸다")
    fun measureNothing() = runSuspend {
        val backlog = service.measure()

        assertEquals(NOW, backlog.measuredAt)
        assertEquals(
            listOf(NotificationStatus.REQUESTED, NotificationStatus.PROCESSING, NotificationStatus.RETRY_WAIT)
                .associateWith { NotificationStatusBacklog(count = 0, oldestSince = null) },
            backlog.inProgress,
        )
        assertEquals(0, backlog.deadCount)
    }

    @Test
    @DisplayName("상태마다 수와 가장 오래 머문 시각을 따로 낸다")
    fun measurePerStatus() = runSuspend {
        persistence.put(NotificationStatus.REQUESTED, NOW.minusSeconds(30))
        persistence.put(NotificationStatus.REQUESTED, NOW.minusSeconds(90))
        persistence.put(NotificationStatus.RETRY_WAIT, NOW.minusSeconds(10))

        val inProgress = service.measure().inProgress

        assertEquals(
            NotificationStatusBacklog(count = 2, oldestSince = NOW.minusSeconds(90)),
            inProgress[NotificationStatus.REQUESTED],
        )
        assertEquals(
            NotificationStatusBacklog(count = 1, oldestSince = NOW.minusSeconds(10)),
            inProgress[NotificationStatus.RETRY_WAIT],
        )
    }

    @Test
    @DisplayName("끝난 알림은 빼고 DEAD 알림은 수만 낸다")
    fun countDeadOnly() = runSuspend {
        persistence.put(NotificationStatus.SENT, NOW.minusSeconds(100))
        persistence.put(NotificationStatus.SUPPRESSED, NOW.minusSeconds(100))
        persistence.put(NotificationStatus.DEAD, NOW.minusSeconds(100))

        val backlog = service.measure()

        assertEquals(1, backlog.deadCount)
        assertEquals(0, backlog.inProgress.values.sumOf { it.count })
    }
}
