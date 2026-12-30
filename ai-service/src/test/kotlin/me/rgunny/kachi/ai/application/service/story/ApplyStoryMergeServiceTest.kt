package me.rgunny.kachi.ai.application.service.story

import java.util.UUID
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlinx.coroutines.runBlocking
import me.rgunny.kachi.ai.application.exception.StoryMergeCycleException
import me.rgunny.kachi.ai.application.exception.StoryRecordConflictException
import me.rgunny.kachi.ai.application.port.inbound.story.model.ApplyStoryMergeCommand
import me.rgunny.kachi.ai.application.port.outbound.outbox.model.StoryArticlesExcludedEvent
import me.rgunny.kachi.ai.application.port.outbound.summary.model.DraftDiscardReason
import me.rgunny.kachi.ai.domain.keyword.AiKeyword
import me.rgunny.kachi.ai.domain.quarantine.StoryQuarantineStatus
import me.rgunny.kachi.ai.domain.story.PendingArticles
import me.rgunny.kachi.ai.domain.story.StoryId
import me.rgunny.kachi.ai.fake.FakeAiOutboxEventSerializer
import me.rgunny.kachi.ai.fake.FakeStoryQuarantinePersistencePort
import me.rgunny.kachi.ai.fake.InMemoryStoryStore
import me.rgunny.kachi.ai.fake.RecordingStorySummaryMetrics
import me.rgunny.kachi.ai.fixture.AiTestFixture
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test

@DisplayName("ApplyStoryMergeService")
class ApplyStoryMergeServiceTest {

    private val store = InMemoryStoryStore()
    private val metrics = RecordingStorySummaryMetrics()
    private val quarantinePort = FakeStoryQuarantinePersistencePort(store)
    private val serializer = FakeAiOutboxEventSerializer()
    private val service = ApplyStoryMergeService(
        aiStoryPersistencePort = store,
        aiStoryArticlePersistencePort = store,
        storyQuarantinePersistencePort = quarantinePort,
        mergedStoryResolver = MergedStoryResolver(store),
        excludedArticleNotifier = ExcludedArticleNotifier(store, serializer),
        metrics = metrics,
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
    @DisplayName("흡수된 story의 초안을 버리면 센다")
    fun countDiscardedDraft() = runBlocking {
        store.stories[AiTestFixture.STORY_ID] = AiTestFixture.aiStory()
        store.stories[AiTestFixture.OTHER_STORY_ID] = AiTestFixture.aiStory(storyId = AiTestFixture.OTHER_STORY_ID)
            .openRound(stepSize = AiTestFixture.STEP_SIZE, now = AiTestFixture.NOW)
            .applyStep(AiTestFixture.summaryStep(throughSeq = 1), AiTestFixture.NOW)

        service.apply(command)
        service.apply(command)

        assertEquals(listOf(DraftDiscardReason.STORY_MERGED), metrics.discardedDrafts)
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
    @DisplayName("흡수된 story의 분리 응답을 기다리는 기사는 상태 그대로 흡수한 story의 마지막 번호 뒤로 옮긴다")
    fun moveSplitPending() = runBlocking {
        store.stories[AiTestFixture.STORY_ID] = AiTestFixture.aiStory()
        val absorbed = AiTestFixture.aiStory(storyId = AiTestFixture.OTHER_STORY_ID)
            .accept(null, AiTestFixture.NOW, AiTestFixture.SCHEDULE, AiTestFixture.NOW)
        store.stories[AiTestFixture.OTHER_STORY_ID] = absorbed
        store.articles[newsId(1)] = AiTestFixture.storyArticle(newsId = newsId(1), storyId = AiTestFixture.OTHER_STORY_ID)
            .awaitSplit(AiTestFixture.SPLIT_REQUEST_ID, AiTestFixture.NOW)
        store.articles[newsId(2)] =
            AiTestFixture.storyArticle(newsId = newsId(2), storyId = AiTestFixture.OTHER_STORY_ID, seq = 2)

        service.apply(command)

        assertEquals(3, store.articles.getValue(newsId(2)).seq)
        val waiting = store.articles.getValue(newsId(1))
        assertEquals(AiTestFixture.STORY_ID, waiting.storyId)
        assertEquals(4, waiting.seq)
        assertEquals(AiTestFixture.SPLIT_REQUEST_ID, waiting.split.requestId)
        assertEquals(4, store.stories.getValue(AiTestFixture.STORY_ID).lastSeq)
    }

    @Test
    @DisplayName("흡수된 story가 알리지 않은 제외 기사는 그 story의 마지막 번호로 이벤트를 함께 쓴다")
    fun notifyExclusionsOfAbsorbedStory() = runBlocking {
        store.stories[AiTestFixture.STORY_ID] = AiTestFixture.aiStory()
        val excluded = AiTestFixture.storyArticle(newsId = newsId(1), storyId = AiTestFixture.OTHER_STORY_ID)
            .exclude(AiTestFixture.articleExclusion())
        store.articles[newsId(1)] = excluded
        store.stories[AiTestFixture.OTHER_STORY_ID] = AiTestFixture.aiStory(storyId = AiTestFixture.OTHER_STORY_ID)
            .accept(null, AiTestFixture.NOW, AiTestFixture.SCHEDULE, AiTestFixture.NOW)
            .openRound(stepSize = 4, now = AiTestFixture.NOW)
            .excludeArticle(excluded, PendingArticles(count = 1, oldestAttachedAt = AiTestFixture.NOW), AiTestFixture.NOW)

        service.apply(command)

        val event = serializer.serialized.single() as StoryArticlesExcludedEvent
        assertEquals(AiTestFixture.OTHER_STORY_ID.value, event.storyId)
        assertEquals(2, event.cutSeq)
        assertEquals(listOf(newsId(1)), event.articles.map { it.newsId })
        assertEquals(1, store.outboxes.size)
        assertEquals(AiTestFixture.STORY_ID, store.articles.getValue(newsId(1)).storyId)
        assertTrue(store.stories.getValue(AiTestFixture.STORY_ID).unnotifiedExclusions.isEmpty())
    }

    @Test
    @DisplayName("흡수된 story가 격리 중이었으면 격리 기록을 병합으로 닫는다")
    fun closeQuarantineOfAbsorbedStory() = runBlocking {
        store.stories[AiTestFixture.STORY_ID] = AiTestFixture.aiStory()
        store.stories[AiTestFixture.OTHER_STORY_ID] =
            AiTestFixture.quarantined(AiTestFixture.aiStory(storyId = AiTestFixture.OTHER_STORY_ID))
        quarantinePort.put(AiTestFixture.storyQuarantine(storyId = AiTestFixture.OTHER_STORY_ID))

        service.apply(command)

        assertEquals(StoryQuarantineStatus.MERGED, store.closedQuarantines.single().status)
        assertFalse(store.stories.getValue(AiTestFixture.OTHER_STORY_ID).quarantined)
        assertEquals(2, store.stories.getValue(AiTestFixture.STORY_ID).pendingCount)
    }

    @Test
    @DisplayName("흡수한 story가 흡수된 story로 이어지면 순환으로 끝낸다")
    fun rejectCycle() = runBlocking<Unit> {
        store.stories[AiTestFixture.OTHER_STORY_ID] = AiTestFixture.aiStory(storyId = AiTestFixture.OTHER_STORY_ID)
        store.stories[AiTestFixture.STORY_ID] =
            AiTestFixture.aiStory().mergeInto(AiTestFixture.OTHER_STORY_ID, AiTestFixture.NOW)

        assertFailsWith<StoryMergeCycleException> { service.apply(command) }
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
