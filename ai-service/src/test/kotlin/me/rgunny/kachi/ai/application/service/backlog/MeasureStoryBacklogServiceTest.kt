package me.rgunny.kachi.ai.application.service.backlog

import java.time.Duration
import kotlin.test.assertEquals
import kotlinx.coroutines.runBlocking
import me.rgunny.kachi.ai.application.port.inbound.backlog.model.StoryBacklog
import me.rgunny.kachi.ai.domain.quarantine.StoryQuarantine
import me.rgunny.kachi.ai.fake.FakeStoryQuarantinePersistencePort
import me.rgunny.kachi.ai.fake.InMemoryStoryStore
import me.rgunny.kachi.ai.fixture.AiTestFixture
import me.rgunny.kachi.ai.fixture.AiTestFixture.NOW
import me.rgunny.kachi.ai.fixture.AiTestFixture.OTHER_STORY_ID
import me.rgunny.kachi.ai.fixture.AiTestFixture.STORY_ID
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test

@DisplayName("MeasureStoryBacklogService")
class MeasureStoryBacklogServiceTest {

    private val store = InMemoryStoryStore()
    private val quarantines = FakeStoryQuarantinePersistencePort()
    private val service = MeasureStoryBacklogService(store, quarantines, AiTestFixture.CLOCK)

    @Test
    @DisplayName("기다리는 기사와 격리된 story가 없으면 시각은 null이고 수는 0이다")
    fun measureNothing() = runBlocking {
        val backlog = service.measure()

        assertEquals(
            StoryBacklog(measuredAt = NOW, oldestPendingAt = null, quarantinedCount = 0, oldestQuarantinedAt = null),
            backlog
        )
    }

    @Test
    @DisplayName("격리된 story는 가장 오래 기다렸어도 요약 대기에서 뺀다")
    fun excludeQuarantinedStoryFromPending() = runBlocking {
        val pendingAt = NOW.minus(Duration.ofMinutes(20))
        store.save(AiTestFixture.aiStory(storyId = STORY_ID, attachedAt = NOW.minus(Duration.ofHours(5))))
        store.save(AiTestFixture.aiStory(storyId = OTHER_STORY_ID, attachedAt = pendingAt))
        saveQuarantine(AiTestFixture.storyQuarantine(storyId = STORY_ID, consecutiveFailures = 3, updatedAt = NOW))

        val backlog = service.measure()

        assertEquals(pendingAt, backlog.oldestPendingAt)
        assertEquals(1, backlog.quarantinedCount)
    }

    @Test
    @DisplayName("실패만 쌓인 story와 격리가 풀린 story는 격리로 세지 않고 요약 대기에 든다")
    fun countOnlyQuarantinedStories() = runBlocking {
        val pendingAt = NOW.minus(Duration.ofHours(5))
        store.save(AiTestFixture.aiStory(storyId = STORY_ID, attachedAt = pendingAt))
        saveQuarantine(AiTestFixture.storyQuarantine(storyId = STORY_ID, consecutiveFailures = 1))
        saveQuarantine(AiTestFixture.storyQuarantine(storyId = OTHER_STORY_ID, consecutiveFailures = 3).release(NOW))

        val backlog = service.measure()

        assertEquals(0, backlog.quarantinedCount)
        assertEquals(null, backlog.oldestQuarantinedAt)
        assertEquals(pendingAt, backlog.oldestPendingAt)
    }

    @Test
    @DisplayName("격리 시각은 격리된 story 가운데 가장 이른 것이다")
    fun findOldestQuarantine() = runBlocking {
        val oldest = NOW.minus(Duration.ofDays(2))
        saveQuarantine(AiTestFixture.storyQuarantine(storyId = STORY_ID, consecutiveFailures = 3, updatedAt = NOW))
        saveQuarantine(AiTestFixture.storyQuarantine(storyId = OTHER_STORY_ID, consecutiveFailures = 3, updatedAt = oldest))

        val backlog = service.measure()

        assertEquals(2, backlog.quarantinedCount)
        assertEquals(oldest, backlog.oldestQuarantinedAt)
    }

    private suspend fun saveQuarantine(quarantine: StoryQuarantine) {
        quarantines.save(quarantine)
    }
}
