package me.rgunny.kachi.ai.adapter.outbound.persistence.quarantine

import java.time.Instant
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.runBlocking
import me.rgunny.kachi.ai.adapter.outbound.persistence.PersistenceAdapterIntegrationTest
import me.rgunny.kachi.ai.adapter.outbound.persistence.story.AiStoryMongoDocument
import me.rgunny.kachi.ai.adapter.outbound.persistence.story.AiStoryPersistenceAdapter
import me.rgunny.kachi.ai.application.port.outbound.quarantine.model.StoryQuarantineCursor
import me.rgunny.kachi.ai.domain.quarantine.StoryQuarantine
import me.rgunny.kachi.ai.domain.quarantine.StoryQuarantineStatus
import me.rgunny.kachi.ai.domain.story.StoryId
import me.rgunny.kachi.ai.fixture.AiTestFixture
import me.rgunny.kachi.ai.support.AiOutboxCollection
import me.rgunny.kachi.ai.support.MongoIndexes
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.data.mongodb.core.ReactiveMongoTemplate
import org.springframework.data.mongodb.core.query.Query

@DisplayName("StoryQuarantinePersistenceAdapter 통합 테스트")
class StoryQuarantinePersistenceAdapterIntegrationTest : PersistenceAdapterIntegrationTest() {

    @Autowired
    private lateinit var adapter: StoryQuarantinePersistenceAdapter

    @Autowired
    private lateinit var mongoTemplate: ReactiveMongoTemplate

    @Autowired
    private lateinit var storyAdapter: AiStoryPersistenceAdapter

    private val outboxes: AiOutboxCollection by lazy { AiOutboxCollection(mongoTemplate) }

    @BeforeEach
    fun cleanUp() {
        mongoTemplate.remove(Query(), StoryQuarantineMongoDocument::class.java).block()
        mongoTemplate.remove(Query(), AiStoryMongoDocument::class.java).block()
        outboxes.clear()
    }

    private suspend fun quarantineStory(storyId: StoryId, quarantinedAt: Instant): StoryQuarantine {
        val story = storyAdapter.findByStoryId(storyId) ?: storyAdapter.save(AiTestFixture.aiStory(storyId = storyId))
        val quarantine = AiTestFixture.storyQuarantine(storyId = storyId, quarantinedAt = quarantinedAt)
        val saved = adapter.saveQuarantined(
            quarantine = quarantine,
            story = AiTestFixture.quarantined(story, quarantinedAt),
            expectedStoryVersion = story.version,
            outbox = AiTestFixture.outbox(eventKey = quarantine.id.value.toString())
        )
        check(saved) { "격리를 저장하지 못했습니다" }

        return quarantine
    }

    private suspend fun release(quarantine: StoryQuarantine): Boolean {
        val story = checkNotNull(storyAdapter.findByStoryId(quarantine.storyId))

        return adapter.saveClosed(quarantine.release(now), story.release(AiTestFixture.SCHEDULE, now), story.version)
    }

    @Test
    @DisplayName("격리 기록과 격리된 story, 발행 대기 이벤트를 함께 저장하고 저장한 그대로 읽는다")
    fun saveQuarantinedWithStoryAndOutbox() = runBlocking {
        val quarantine = quarantineStory(AiTestFixture.STORY_ID, now)

        val found = adapter.findLatest(AiTestFixture.STORY_ID)
        assertEquals(quarantine.id, found?.id)
        assertEquals(quarantine.reason, found?.reason)
        assertEquals(quarantine.attempts, found?.attempts)
        assertEquals(now, storyAdapter.findByStoryId(AiTestFixture.STORY_ID)?.quarantinedAt)
        assertEquals(1, outboxes.findAll().size)
        assertNull(adapter.findLatest(AiTestFixture.OTHER_STORY_ID))
    }

    @Test
    @DisplayName("story의 version이 기대값과 다르면 격리도 해제도 아무것도 쓰지 않는다")
    fun writeNothingOnConflict() = runBlocking {
        val story = storyAdapter.save(AiTestFixture.aiStory())

        val quarantined = adapter.saveQuarantined(
            quarantine = AiTestFixture.storyQuarantine(),
            story = AiTestFixture.quarantined(story, now),
            expectedStoryVersion = story.version + 1,
            outbox = AiTestFixture.outbox(eventKey = "conflict")
        )

        assertFalse(quarantined)
        assertNull(adapter.findLatest(AiTestFixture.STORY_ID))
        assertTrue(outboxes.findAll().isEmpty())

        val quarantine = quarantineStory(AiTestFixture.STORY_ID, now)
        val current = checkNotNull(storyAdapter.findByStoryId(AiTestFixture.STORY_ID))
        assertFalse(
            adapter.saveClosed(quarantine.release(now), current.release(AiTestFixture.SCHEDULE, now), current.version + 1)
        )
        assertEquals(StoryQuarantineStatus.QUARANTINED, adapter.findLatest(AiTestFixture.STORY_ID)?.status)
    }

    @Test
    @DisplayName("해제한 story를 다시 격리하면 기록이 하나 더 생기고 최근 것을 돌려준다")
    fun keepRecordPerQuarantine() = runBlocking {
        val first = quarantineStory(AiTestFixture.STORY_ID, now.minusSeconds(3600))
        assertTrue(release(first))
        val second = quarantineStory(AiTestFixture.STORY_ID, now)

        assertEquals(second.id, adapter.findLatest(AiTestFixture.STORY_ID)?.id)
        assertEquals(listOf(second.id), adapter.findPage(StoryQuarantineStatus.QUARANTINED, after = null, limit = 5).map { it.id })
        assertEquals(listOf(first.id), adapter.findPage(StoryQuarantineStatus.RELEASED, after = null, limit = 5).map { it.id })
    }

    @Test
    @DisplayName("한 상태의 기록을 최근에 격리한 순으로 읽고, 격리 시각이 같은 기록도 빠지거나 겹치지 않는다")
    fun readByPage() = runBlocking {
        val stories = listOf(AiTestFixture.STORY_ID, AiTestFixture.OTHER_STORY_ID, StoryId.of(AiTestFixture.NEWS_ID))
        val ids = stories.map { quarantineStory(it, now).id }.sortedByDescending { it.value }

        val first = adapter.findPage(StoryQuarantineStatus.QUARANTINED, after = null, limit = 2)
        val after = StoryQuarantineCursor(first.last().quarantinedAt, first.last().id)
        val second = adapter.findPage(StoryQuarantineStatus.QUARANTINED, after = after, limit = 2)

        assertEquals(ids, (first + second).map { it.id })
        assertTrue(adapter.findPage(StoryQuarantineStatus.RELEASED, after = null, limit = 2).isEmpty())
    }

    @Test
    @DisplayName("첫 페이지도 다음 페이지도 상태와 격리 시각의 index로 정렬 없이 읽는다")
    fun useStatusIndex() = runBlocking {
        val indexes = MongoIndexes(mongoTemplate)
        val cursor = StoryQuarantineCursor(now, AiTestFixture.storyQuarantine().id)

        listOf(null, cursor).forEach { after ->
            val query = quarantinePageQuery(StoryQuarantineStatus.QUARANTINED, after, limit = 5)

            val names = indexes.chosenFor(StoryQuarantineMongoDocument::class, query)
            assertEquals(setOf("ix_ai_story_quarantines_status_quarantined_at"), names.toSet())
            assertFalse("SORT" in indexes.stagesFor(StoryQuarantineMongoDocument::class, query))
        }
    }

    @Test
    @DisplayName("한 story의 최근 격리 조회는 storyId index를 쓴다")
    fun useStoryIndex() = runBlocking {
        val chosen = MongoIndexes(mongoTemplate).chosenFor(
            StoryQuarantineMongoDocument::class,
            latestQuarantineQuery(AiTestFixture.STORY_ID)
        )

        assertEquals(listOf("ix_ai_story_quarantines_story_quarantined_at"), chosen)
    }

    private companion object {
        val now: Instant = AiTestFixture.NOW
    }
}
