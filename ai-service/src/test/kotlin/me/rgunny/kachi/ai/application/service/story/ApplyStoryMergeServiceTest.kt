package me.rgunny.kachi.ai.application.service.story

import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlinx.coroutines.runBlocking
import me.rgunny.kachi.ai.application.exception.StoryRecordConflictException
import me.rgunny.kachi.ai.application.port.inbound.story.model.ApplyStoryMergeCommand
import me.rgunny.kachi.ai.domain.keyword.AiKeyword
import me.rgunny.kachi.ai.domain.story.StoryId
import me.rgunny.kachi.ai.fake.InMemoryStoryStore
import me.rgunny.kachi.ai.fixture.AiTestFixture
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import java.util.UUID

@DisplayName("ApplyStoryMergeService")
class ApplyStoryMergeServiceTest {

    private val store = InMemoryStoryStore()
    private val service = ApplyStoryMergeService(
        aiStoryPersistencePort = store,
        schedule = AiTestFixture.SCHEDULE,
        clock = AiTestFixture.CLOCK
    )

    private val command = ApplyStoryMergeCommand(
        storyId = AiTestFixture.STORY_ID,
        mergedStoryId = AiTestFixture.OTHER_STORY_ID,
        snapshot = AiTestFixture.storySnapshot(2, listOf("NVIDIA", "tesla"), 2),
        mergedAt = AiTestFixture.NOW
    )

    private fun newsId(index: Int): UUID = UUID.fromString("018f0000-0000-7000-8000-00000000030$index")

    @Test
    @DisplayName("흡수된 story의 미요약 기사를 이어지는 일련번호로 옮기고 병합 뒤의 스냅샷을 반영한다")
    fun movePendingToAbsorbingStory() = runBlocking {
        store.stories[AiTestFixture.STORY_ID] = AiTestFixture.aiStory()
        store.stories[AiTestFixture.OTHER_STORY_ID] =
            AiTestFixture.aiStory(storyId = AiTestFixture.OTHER_STORY_ID, keywords = listOf("tesla"))
        store.articles[newsId(1)] = AiTestFixture.storyArticle(newsId = newsId(1), storyId = AiTestFixture.OTHER_STORY_ID)

        val result = service.apply(command)

        assertFalse(result.replayed)
        assertEquals(1, result.movedPendingCount)
        val absorbed = store.stories.getValue(AiTestFixture.OTHER_STORY_ID)
        assertTrue(absorbed.merged)
        assertEquals(0, absorbed.pendingCount)
        val absorbing = store.stories.getValue(AiTestFixture.STORY_ID)
        assertEquals(2, absorbing.pendingCount)
        assertEquals(listOf(AiKeyword.of("NVIDIA"), AiKeyword.of("tesla")), absorbing.keywords)
        assertEquals(2, absorbing.lastSeq)
        val moved = store.articles.getValue(newsId(1))
        assertEquals(AiTestFixture.STORY_ID, moved.storyId)
        assertEquals(2, moved.seq)
    }

    @Test
    @DisplayName("모르는 story의 병합은 자리표시를 남기고 병합 뒤의 스냅샷을 반영한다")
    fun trackUnknownAbsorbedStory() = runBlocking {
        store.stories[AiTestFixture.STORY_ID] = AiTestFixture.aiStory()

        val result = service.apply(command)

        assertFalse(result.replayed)
        assertEquals(0, result.movedPendingCount)
        val placeholder = store.stories.getValue(AiTestFixture.OTHER_STORY_ID)
        assertEquals(AiTestFixture.STORY_ID, placeholder.mergedInto)
        val absorbing = store.stories.getValue(AiTestFixture.STORY_ID)
        assertEquals(1, absorbing.pendingCount)
        assertEquals(listOf(AiKeyword.of("NVIDIA"), AiKeyword.of("tesla")), absorbing.keywords)
    }

    @Test
    @DisplayName("흡수한 story를 모르면 스냅샷으로 열어 기사를 옮긴다")
    fun openUnknownAbsorbingStory() = runBlocking {
        store.stories[AiTestFixture.OTHER_STORY_ID] = AiTestFixture.aiStory(storyId = AiTestFixture.OTHER_STORY_ID)

        service.apply(command)

        val absorbing = store.stories.getValue(AiTestFixture.STORY_ID)
        assertEquals(1, absorbing.pendingCount)
        assertEquals(2, absorbing.sourceVersion)
        assertEquals(2, absorbing.articleCount)
    }

    @Test
    @DisplayName("이미 반영된 병합은 replayed로 끝낸다")
    fun replayAppliedMerge() = runBlocking {
        store.stories[AiTestFixture.STORY_ID] = AiTestFixture.aiStory()
        store.stories[AiTestFixture.OTHER_STORY_ID] =
            AiTestFixture.aiStory(storyId = AiTestFixture.OTHER_STORY_ID).mergeInto(AiTestFixture.STORY_ID, AiTestFixture.NOW)

        val result = service.apply(command)

        assertTrue(result.replayed)
    }

    @Test
    @DisplayName("흡수한 story가 또 흡수됐으면 체인의 끝으로 옮긴다")
    fun followAbsorbingChain() = runBlocking {
        val finalStoryId = StoryId.of(UUID.fromString("018f0000-0000-7000-8000-0000000000cc"))
        store.stories[finalStoryId] = AiTestFixture.aiStory(storyId = finalStoryId)
        store.stories[AiTestFixture.STORY_ID] =
            AiTestFixture.aiStory().mergeInto(finalStoryId, AiTestFixture.NOW)
        store.stories[AiTestFixture.OTHER_STORY_ID] = AiTestFixture.aiStory(storyId = AiTestFixture.OTHER_STORY_ID)

        service.apply(command)

        assertEquals(finalStoryId, store.stories.getValue(AiTestFixture.OTHER_STORY_ID).mergedInto)
        val finalStory = store.stories.getValue(finalStoryId)
        assertEquals(2, finalStory.pendingCount)
        assertEquals(1, finalStory.sourceVersion)
        assertEquals(listOf(AiKeyword.of("NVIDIA")), finalStory.keywords)
    }

    @Test
    @DisplayName("CAS 경합이 상한을 넘으면 예외로 올려 재전달에 맡긴다")
    fun conflictExhaustsRetries() = runBlocking<Unit> {
        store.stories[AiTestFixture.STORY_ID] = AiTestFixture.aiStory()
        store.stories[AiTestFixture.OTHER_STORY_ID] = AiTestFixture.aiStory(storyId = AiTestFixture.OTHER_STORY_ID)
        store.mergeResult = false

        assertFailsWith<StoryRecordConflictException> { service.apply(command) }
    }
}
