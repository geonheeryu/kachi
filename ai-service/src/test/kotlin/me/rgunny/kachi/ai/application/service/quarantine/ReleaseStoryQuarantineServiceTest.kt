package me.rgunny.kachi.ai.application.service.quarantine

import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlinx.coroutines.runBlocking
import me.rgunny.kachi.ai.application.exception.StoryQuarantineNotFoundException
import me.rgunny.kachi.ai.application.exception.StoryQuarantineNotReleasableException
import me.rgunny.kachi.ai.application.exception.StoryRecordConflictException
import me.rgunny.kachi.ai.application.port.inbound.quarantine.model.ReleaseStoryQuarantineCommand
import me.rgunny.kachi.ai.domain.quarantine.StoryQuarantineStatus
import me.rgunny.kachi.ai.fake.FakeStoryQuarantinePersistencePort
import me.rgunny.kachi.ai.fake.InMemoryStoryStore
import me.rgunny.kachi.ai.fixture.AiTestFixture
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test

@DisplayName("ReleaseStoryQuarantineService")
class ReleaseStoryQuarantineServiceTest {

    private val store = InMemoryStoryStore()
    private val port = FakeStoryQuarantinePersistencePort(store)
    private val service = ReleaseStoryQuarantineService(
        storyQuarantinePersistencePort = port,
        aiStoryPersistencePort = store,
        schedule = AiTestFixture.SCHEDULE,
        clock = AiTestFixture.CLOCK
    )

    private val command = ReleaseStoryQuarantineCommand(storyId = AiTestFixture.STORY_ID)

    @BeforeEach
    fun saveQuarantinedStory() = runBlocking {
        store.save(AiTestFixture.quarantined(AiTestFixture.aiStory(), AiTestFixture.NOW))

        Unit
    }

    @Test
    @DisplayName("기록을 닫고 story를 예정 시각이 있는 요약 대상으로 되돌린다")
    fun releaseQuarantinedStory() = runBlocking {
        val quarantine = AiTestFixture.storyQuarantine()
        port.put(quarantine)

        val result = service.release(command)

        val story = store.stories.getValue(AiTestFixture.STORY_ID)
        assertEquals(StoryQuarantineStatus.RELEASED, result.quarantine.status)
        assertEquals(AiTestFixture.NOW, result.releasedAt)
        assertEquals(AiTestFixture.NOW, port.quarantines.getValue(quarantine.id).closedAt)
        assertFalse(story.quarantined)
        assertEquals(AiTestFixture.NOW.plus(AiTestFixture.SCHEDULE.firstMaxWait), story.summaryDueAt)
    }

    @Test
    @DisplayName("다시 격리된 story는 가장 최근 격리를 해제한다")
    fun releaseLatest() = runBlocking {
        val first = AiTestFixture.storyQuarantine(quarantinedAt = AiTestFixture.NOW.minusSeconds(3600))
        val latest = AiTestFixture.storyQuarantine()
        port.put(first.release(AiTestFixture.NOW.minusSeconds(1800)))
        port.put(latest)

        assertEquals(latest.id, service.release(command).quarantine.id)
    }

    @Test
    @DisplayName("기록과 story의 격리 시각이 계속 다르면 아무것도 닫지 않는다")
    fun rejectMismatchedQuarantine() = runBlocking {
        val stale = AiTestFixture.storyQuarantine(quarantinedAt = AiTestFixture.NOW.minusSeconds(3600))
        port.put(stale)

        assertFailsWith<StoryRecordConflictException> { service.release(command) }

        assertEquals(StoryQuarantineStatus.QUARANTINED, port.quarantines.getValue(stale.id).status)
        assertTrue(store.stories.getValue(AiTestFixture.STORY_ID).quarantined)
    }

    @Test
    @DisplayName("기록이 없으면 해제할 대상이 없다")
    fun rejectUnknownStory() = runBlocking {
        assertFailsWith<StoryQuarantineNotFoundException> { service.release(command) }

        Unit
    }

    @Test
    @DisplayName("이미 해제한 격리는 다시 해제할 수 없다")
    fun rejectNotQuarantined() = runBlocking {
        port.put(AiTestFixture.storyQuarantine().release(AiTestFixture.NOW))

        assertFailsWith<StoryQuarantineNotReleasableException> { service.release(command) }

        Unit
    }
}
