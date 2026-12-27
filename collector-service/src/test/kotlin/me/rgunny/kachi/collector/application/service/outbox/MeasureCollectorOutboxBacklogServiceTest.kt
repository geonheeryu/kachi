package me.rgunny.kachi.collector.application.service.outbox

import java.time.Duration
import java.time.Instant
import kotlin.test.assertEquals
import kotlinx.coroutines.runBlocking
import me.rgunny.kachi.collector.application.port.inbound.outbox.model.CollectorOutboxBacklog
import me.rgunny.kachi.collector.domain.outbox.CollectorOutbox
import me.rgunny.kachi.collector.domain.outbox.CollectorOutboxClaim
import me.rgunny.kachi.collector.domain.outbox.CollectorOutboxStatus
import me.rgunny.kachi.collector.fake.FakeCollectorOutboxPersistencePort
import me.rgunny.kachi.collector.fixture.CollectorTestFixture
import me.rgunny.kachi.collector.fixture.CollectorTestFixture.NOW
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test

@DisplayName("MeasureCollectorOutboxBacklogService")
class MeasureCollectorOutboxBacklogServiceTest {

    private val outboxPersistencePort = FakeCollectorOutboxPersistencePort()
    private val service = MeasureCollectorOutboxBacklogService(outboxPersistencePort, CollectorTestFixture.CLOCK)

    @Test
    @DisplayName("밀린 행이 없으면 시각은 null이고 수는 0이다")
    fun measureNothing() = runBlocking {
        assertEquals(CollectorOutboxBacklog(measuredAt = NOW, oldestPendingAt = null, deadCount = 0), service.measure())
    }

    @Test
    @DisplayName("재시도 시각을 기다리는 행도 만든 시각부터 밀린 것으로 본다")
    fun includeRowWaitingForRetry() = runBlocking {
        val createdAt = NOW.minus(Duration.ofMinutes(20))
        store(CollectorOutboxStatus.PENDING, createdAt, nextRetryAt = NOW.plusSeconds(60))

        assertEquals(createdAt, service.measure().oldestPendingAt)
    }

    @Test
    @DisplayName("claim한 채 멈춘 행이 가장 오래됐으면 그 행의 생성 시각이다")
    fun includeClaimedRow() = runBlocking {
        val createdAt = NOW.minus(Duration.ofHours(1))
        store(CollectorOutboxStatus.PENDING, NOW.minus(Duration.ofMinutes(20)))
        store(CollectorOutboxStatus.PUBLISHING, createdAt)

        assertEquals(createdAt, service.measure().oldestPendingAt)
    }

    @Test
    @DisplayName("발행한 행과 DEAD 행은 기다린 시간에서 빼고 DEAD 행의 수를 센다")
    fun countDeadRows() = runBlocking {
        store(CollectorOutboxStatus.PUBLISHED, NOW.minus(Duration.ofDays(1)))
        store(CollectorOutboxStatus.DEAD, NOW.minus(Duration.ofHours(3)))
        store(CollectorOutboxStatus.DEAD, NOW.minus(Duration.ofHours(2)))

        assertEquals(CollectorOutboxBacklog(measuredAt = NOW, oldestPendingAt = null, deadCount = 2), service.measure())
    }

    private fun store(status: CollectorOutboxStatus, createdAt: Instant, nextRetryAt: Instant = createdAt) {
        outboxPersistencePort.store(outboxOf(status, createdAt, nextRetryAt))
    }

    private fun outboxOf(status: CollectorOutboxStatus, createdAt: Instant, nextRetryAt: Instant): CollectorOutbox {
        return CollectorTestFixture.restoredOutbox(
            status = status,
            nextRetryAt = nextRetryAt,
            publishedAt = NOW.takeIf { status == CollectorOutboxStatus.PUBLISHED },
            claim = CollectorOutboxClaim(claimedBy = CollectorTestFixture.RELAY_PUBLISHER_ID, claimedAt = createdAt)
                .takeIf { status == CollectorOutboxStatus.PUBLISHING },
            createdAt = createdAt
        )
    }
}
