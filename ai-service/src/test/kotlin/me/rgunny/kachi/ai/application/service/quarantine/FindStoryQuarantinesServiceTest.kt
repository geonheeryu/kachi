package me.rgunny.kachi.ai.application.service.quarantine

import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlinx.coroutines.runBlocking
import me.rgunny.kachi.ai.application.port.inbound.quarantine.model.FindStoryQuarantinesQuery
import me.rgunny.kachi.ai.domain.quarantine.StoryQuarantineStatus
import me.rgunny.kachi.ai.fake.FakeStoryQuarantinePersistencePort
import me.rgunny.kachi.ai.fake.InMemoryStoryStore
import me.rgunny.kachi.ai.fixture.AiTestFixture
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test

@DisplayName("FindStoryQuarantinesService")
class FindStoryQuarantinesServiceTest {

    private val now = AiTestFixture.NOW
    private val port = FakeStoryQuarantinePersistencePort(InMemoryStoryStore())
    private val service = FindStoryQuarantinesService(storyQuarantinePersistencePort = port)

    @Test
    @DisplayName("한 상태의 기록만 최근에 격리한 순으로 나눠 읽는다")
    fun readByPage() = runBlocking {
        val recent = AiTestFixture.storyQuarantine()
        val old = AiTestFixture.storyQuarantine(storyId = AiTestFixture.OTHER_STORY_ID, quarantinedAt = now.minusSeconds(60))
        listOf(recent, old, AiTestFixture.storyQuarantine().release(now)).forEach(port::put)

        val first = service.find(FindStoryQuarantinesQuery(StoryQuarantineStatus.QUARANTINED, after = null, size = 1))
        val second = service.find(FindStoryQuarantinesQuery(StoryQuarantineStatus.QUARANTINED, after = first.next, size = 1))

        assertEquals(listOf(recent.id), first.quarantines.map { it.id })
        assertEquals(listOf(old.id), second.quarantines.map { it.id })
        assertNull(second.next)
    }
}
