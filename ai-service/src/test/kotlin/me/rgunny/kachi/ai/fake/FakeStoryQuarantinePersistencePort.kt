package me.rgunny.kachi.ai.fake

import me.rgunny.kachi.ai.application.port.outbound.quarantine.StoryQuarantinePersistencePort
import me.rgunny.kachi.ai.application.port.outbound.quarantine.model.StoryQuarantineCursor
import me.rgunny.kachi.ai.domain.outbox.AiOutbox
import me.rgunny.kachi.ai.domain.quarantine.StoryQuarantine
import me.rgunny.kachi.ai.domain.quarantine.StoryQuarantineId
import me.rgunny.kachi.ai.domain.quarantine.StoryQuarantineStatus
import me.rgunny.kachi.ai.domain.story.AiStory
import me.rgunny.kachi.ai.domain.story.StoryId

/**
 * 격리 기록은 메모리에 두고 story의 전이는 [store]에 쓰는 fake.
 */
class FakeStoryQuarantinePersistencePort(
    private val store: InMemoryStoryStore
) : StoryQuarantinePersistencePort {

    val quarantines = mutableMapOf<StoryQuarantineId, StoryQuarantine>()

    override suspend fun findLatest(storyId: StoryId): StoryQuarantine? {
        return quarantines.values.filter { it.storyId == storyId }.maxByOrNull { it.quarantinedAt }
    }

    override suspend fun findAll(status: StoryQuarantineStatus): List<StoryQuarantine> {
        return quarantines.values.filter { it.status == status }
    }

    override suspend fun findPage(
        status: StoryQuarantineStatus,
        after: StoryQuarantineCursor?,
        limit: Int
    ): List<StoryQuarantine> {
        return findAll(status)
            .sortedWith(compareByDescending<StoryQuarantine> { it.quarantinedAt }.thenByDescending { it.id.value })
            .filter {
                after == null || it.quarantinedAt < after.quarantinedAt ||
                    (it.quarantinedAt == after.quarantinedAt && it.id.value < after.quarantineId.value)
            }
            .take(limit)
    }

    override suspend fun saveQuarantined(
        quarantine: StoryQuarantine,
        story: AiStory,
        expectedStoryVersion: Long,
        outbox: AiOutbox
    ): Boolean {
        if (!store.update(story, expectedStoryVersion)) {
            return false
        }
        quarantines[quarantine.id] = quarantine
        store.outboxes += outbox

        return true
    }

    override suspend fun saveClosed(
        quarantine: StoryQuarantine,
        story: AiStory,
        expectedStoryVersion: Long
    ): Boolean {
        if (!store.update(story, expectedStoryVersion)) {
            return false
        }
        quarantines[quarantine.id] = quarantine

        return true
    }

    /**
     * 저장된 기록을 미리 채워 두는 함수.
     */
    fun put(quarantine: StoryQuarantine) {
        quarantines[quarantine.id] = quarantine
    }
}
