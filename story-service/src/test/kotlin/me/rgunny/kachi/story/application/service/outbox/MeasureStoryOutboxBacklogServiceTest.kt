package me.rgunny.kachi.story.application.service.outbox

import java.time.Duration
import java.time.Instant
import kotlin.test.assertEquals
import kotlinx.coroutines.runBlocking
import me.rgunny.kachi.story.application.port.inbound.outbox.model.StoryOutboxBacklog
import me.rgunny.kachi.story.domain.outbox.StoryOutbox
import me.rgunny.kachi.story.domain.outbox.StoryOutboxClaim
import me.rgunny.kachi.story.domain.outbox.StoryOutboxStatus
import me.rgunny.kachi.story.fake.FakeStoryOutboxPersistencePort
import me.rgunny.kachi.story.fixture.StoryTestFixture
import me.rgunny.kachi.story.fixture.StoryTestFixture.NOW
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test

@DisplayName("MeasureStoryOutboxBacklogService")
class MeasureStoryOutboxBacklogServiceTest {

    private val outboxPersistencePort = FakeStoryOutboxPersistencePort()
    private val service = MeasureStoryOutboxBacklogService(outboxPersistencePort, StoryTestFixture.CLOCK)

    @Test
    @DisplayName("밀린 행이 없으면 시각은 null이고 수는 0이다")
    fun measureNothing() = runBlocking {
        assertEquals(StoryOutboxBacklog(measuredAt = NOW, oldestPendingAt = null, deadCount = 0), service.measure())
    }

    @Test
    @DisplayName("재시도 시각을 기다리는 행도 만든 시각부터 밀린 것으로 본다")
    fun includeRowWaitingForRetry() = runBlocking {
        val createdAt = NOW.minus(Duration.ofMinutes(20))
        store(StoryOutboxStatus.PENDING, createdAt, nextRetryAt = NOW.plusSeconds(60))

        assertEquals(createdAt, service.measure().oldestPendingAt)
    }

    @Test
    @DisplayName("claim한 채 멈춘 행이 가장 오래됐으면 그 행의 생성 시각이다")
    fun includeClaimedRow() = runBlocking {
        val createdAt = NOW.minus(Duration.ofHours(1))
        store(StoryOutboxStatus.PENDING, NOW.minus(Duration.ofMinutes(20)))
        store(StoryOutboxStatus.PUBLISHING, createdAt)

        assertEquals(createdAt, service.measure().oldestPendingAt)
    }

    @Test
    @DisplayName("발행한 행과 DEAD 행은 기다린 시간에서 빼고 DEAD 행의 수를 센다")
    fun countDeadRows() = runBlocking {
        store(StoryOutboxStatus.PUBLISHED, NOW.minus(Duration.ofDays(1)))
        store(StoryOutboxStatus.DEAD, NOW.minus(Duration.ofHours(3)))
        store(StoryOutboxStatus.DEAD, NOW.minus(Duration.ofHours(2)))

        assertEquals(StoryOutboxBacklog(measuredAt = NOW, oldestPendingAt = null, deadCount = 2), service.measure())
    }

    private fun store(status: StoryOutboxStatus, createdAt: Instant, nextRetryAt: Instant = createdAt) {
        outboxPersistencePort.store(outboxOf(status, createdAt, nextRetryAt))
    }

    private fun outboxOf(status: StoryOutboxStatus, createdAt: Instant, nextRetryAt: Instant): StoryOutbox {
        return StoryTestFixture.restoredOutbox(
            status = status,
            nextRetryAt = nextRetryAt,
            publishedAt = NOW.takeIf { status == StoryOutboxStatus.PUBLISHED },
            claim = StoryOutboxClaim(claimedBy = StoryTestFixture.RELAY_PUBLISHER_ID, claimedAt = createdAt)
                .takeIf { status == StoryOutboxStatus.PUBLISHING },
            createdAt = createdAt
        )
    }
}
