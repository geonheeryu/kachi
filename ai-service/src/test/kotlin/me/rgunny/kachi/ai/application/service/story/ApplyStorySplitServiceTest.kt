package me.rgunny.kachi.ai.application.service.story

import java.time.Instant
import java.util.UUID
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.runBlocking
import me.rgunny.kachi.ai.application.exception.StoryArticleNotRecordedException
import me.rgunny.kachi.ai.application.exception.StoryRecordConflictException
import me.rgunny.kachi.ai.application.port.inbound.story.model.ApplyStorySplitCommand
import me.rgunny.kachi.ai.application.port.outbound.outbox.model.StoryArticlesExcludedEvent
import me.rgunny.kachi.ai.application.port.outbound.summary.model.DraftDiscardReason
import me.rgunny.kachi.ai.domain.keyword.AiKeyword
import me.rgunny.kachi.ai.domain.story.AiStory
import me.rgunny.kachi.ai.domain.story.AiStoryArticle
import me.rgunny.kachi.ai.domain.story.AiStoryArticleStatus
import me.rgunny.kachi.ai.domain.story.PendingArticles
import me.rgunny.kachi.ai.domain.story.StoryId
import me.rgunny.kachi.ai.fake.FakeAiOutboxEventSerializer
import me.rgunny.kachi.ai.fake.InMemoryStoryStore
import me.rgunny.kachi.ai.fake.RecordingStorySummaryMetrics
import me.rgunny.kachi.ai.fixture.AiTestFixture
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test

@DisplayName("ApplyStorySplitService")
class ApplyStorySplitServiceTest {

    private val now = AiTestFixture.NOW
    private val schedule = AiTestFixture.SCHEDULE
    private val origin = AiTestFixture.STORY_ID
    private val newStory = AiTestFixture.OTHER_STORY_ID
    private val store = InMemoryStoryStore()
    private val metrics = RecordingStorySummaryMetrics()
    private val serializer = FakeAiOutboxEventSerializer()
    private val service = ApplyStorySplitService(
        aiStoryPersistencePort = store,
        aiStoryArticlePersistencePort = store,
        mergedStoryResolver = MergedStoryResolver(store),
        excludedArticleNotifier = ExcludedArticleNotifier(store, serializer),
        metrics = metrics,
        schedule = schedule,
        clock = AiTestFixture.CLOCK
    )

    private fun newsId(index: Int): UUID = UUID.fromString("018f0000-0000-7000-8000-00000000040$index")

    private fun command(vararg indexes: Int, splitAt: Instant = now): ApplyStorySplitCommand {
        return ApplyStorySplitCommand(
            storyId = origin,
            newStoryId = newStory,
            newsIds = indexes.map(::newsId),
            snapshot = AiTestFixture.storySnapshot(5, listOf("NVIDIA"), 2),
            newSnapshot = AiTestFixture.storySnapshot(0, listOf("GPU"), indexes.size),
            splitAt = splitAt
        )
    }

    /** 미요약 기사 [count]건이 붙은 story와 그 기사 사본을 저장하는 함수. */
    private fun givenStory(
        storyId: StoryId = origin,
        count: Int = 4,
        firstIndex: Int = 1
    ): AiStory {
        val story = (2..count).fold(AiTestFixture.aiStory(storyId, keywords = listOf("NVIDIA", "GPU"))) { story, _ ->
            story.accept(null, now, schedule, now)
        }
        store.stories[storyId] = story
        (1..count).forEach { seq ->
            val id = newsId(firstIndex + seq - 1)
            store.articles[id] = AiTestFixture.storyArticle(newsId = id, storyId = storyId, seq = seq.toLong())
        }

        return story
    }

    private fun story(storyId: StoryId): AiStory = store.stories.getValue(storyId)

    private fun article(index: Int): AiStoryArticle = store.articles.getValue(newsId(index))

    private fun put(article: AiStoryArticle) {
        store.articles[article.newsId] = article
    }

    @Test
    @DisplayName("미요약 기사를 처음 보는 새 story로 옮기고 두 story에 분리 뒤 스냅샷을 반영한다")
    fun movePendingToNewStory() = runBlocking {
        givenStory()

        val result = service.apply(command(2, 4))

        assertEquals(newStory, result.storyId)
        assertEquals(2, result.movedCount)
        assertEquals(0, result.answeredRequestCount)
        assertEquals(listOf(1L, 2L), listOf(article(2).seq, article(4).seq))
        assertEquals(newStory, article(2).storyId)
        assertEquals(2, story(newStory).pendingCount)
        assertEquals(listOf(AiKeyword.of("GPU")), story(newStory).keywords)
        assertEquals(2, story(origin).pendingCount)
        assertEquals(listOf(AiKeyword.of("NVIDIA")), story(origin).keywords)
        assertEquals(5, story(origin).sourceVersion)
    }

    @Test
    @DisplayName("이미 알린 기사는 원 story에 두고 새 story를 열지 않으며 원 story의 스냅샷만 반영한다")
    fun leaveSummarizedArticles() = runBlocking {
        store.stories[origin] = AiTestFixture.summarized(givenStory())

        val result = service.apply(command(1, 2))

        assertEquals(0, result.movedCount)
        assertEquals(origin, article(1).storyId)
        assertNull(store.stories[newStory])
        assertEquals(listOf(AiKeyword.of("NVIDIA")), story(origin).keywords)
    }

    @Test
    @DisplayName("분리 응답을 기다리던 기사는 워터마크 아래여도 새 story의 미요약 기사가 된다")
    fun moveSplitPendingBelowWatermark() = runBlocking {
        store.stories[origin] = AiTestFixture.summarized(givenStory())
        put(article(1).awaitSplit(AiTestFixture.SPLIT_REQUEST_ID, now))

        val result = service.apply(command(1))

        assertEquals(1, result.movedCount)
        assertEquals(1, result.answeredRequestCount)
        assertEquals(AiStoryArticleStatus.ACTIVE, article(1).status)
        assertFalse(article(1).split.awaiting)
        assertEquals(1, story(newStory).pendingCount)
    }

    @Test
    @DisplayName("새 story가 이미 흡수됐으면 흡수 체인의 끝으로 옮긴다")
    fun followMergedNewStory() = runBlocking {
        val survivor = StoryId.of(UUID.fromString("018f0000-0000-7000-8000-0000000000cc"))
        givenStory()
        store.stories[survivor] = AiTestFixture.aiStory(storyId = survivor)
        store.stories[newStory] = AiStory.trackMerged(newStory, survivor, now)

        val result = service.apply(command(2))

        assertEquals(survivor, result.storyId)
        assertEquals(survivor, article(2).storyId)
        assertEquals(2, article(2).seq)
        assertEquals(listOf(AiKeyword.of("NVIDIA")), story(survivor).keywords)
    }

    @Test
    @DisplayName("원 story를 만든 앞의 분리보다 먼저 온 뒤의 분리는 원 story를 분리 뒤 스냅샷으로 열고, 앞의 분리가 이를 되돌리지 않는다")
    fun openOriginOfLaterSplit() = runBlocking {
        val third = StoryId.of(UUID.fromString("018f0000-0000-7000-8000-0000000000cc"))
        givenStory()

        service.apply(
            ApplyStorySplitCommand(
                storyId = newStory,
                newStoryId = third,
                newsIds = listOf(newsId(1)),
                snapshot = AiTestFixture.storySnapshot(3, listOf("HBM"), 1),
                newSnapshot = AiTestFixture.storySnapshot(0, listOf("GPU"), 1),
                splitAt = now.plusSeconds(1)
            )
        )
        assertEquals(0, story(newStory).pendingCount)

        service.apply(command(1, 2))

        assertEquals(third, article(1).storyId)
        assertEquals(newStory, article(2).storyId)
        assertEquals(1, story(newStory).pendingCount)
        assertEquals(3, story(newStory).sourceVersion)
        assertEquals(listOf(AiKeyword.of("HBM")), story(newStory).keywords)
    }

    @Test
    @DisplayName("원 story가 흡수됐으면 흡수한 story의 기사를 옮기고, 원 story의 스냅샷은 흡수한 story에 반영하지 않는다")
    fun moveFromAbsorbingStory() = runBlocking {
        val absorbing = StoryId.of(UUID.fromString("018f0000-0000-7000-8000-0000000000cc"))
        val before = givenStory(storyId = absorbing)
        store.stories[origin] = AiStory.trackMerged(origin, absorbing, now)

        val result = service.apply(command(2))

        assertEquals(1, result.movedCount)
        assertEquals(newStory, article(2).storyId)
        assertEquals(3, story(absorbing).pendingCount)
        assertEquals(before.keywords, story(absorbing).keywords)
        assertEquals(before.sourceVersion, story(absorbing).sourceVersion)
        assertEquals(1, story(newStory).pendingCount)
    }

    @Test
    @DisplayName("새 story가 원 story에 도로 흡수됐으면 기다리던 기사만 새 번호로 되돌린다")
    fun returnToOriginWhenMergedBack() = runBlocking {
        givenStory()
        put(article(1).awaitSplit(AiTestFixture.SPLIT_REQUEST_ID, now))
        store.stories[newStory] = AiStory.trackMerged(newStory, origin, now)

        val result = service.apply(command(1, 2))

        assertEquals(1, result.movedCount)
        assertEquals(5, article(1).seq)
        assertEquals(AiStoryArticleStatus.ACTIVE, article(1).status)
        assertEquals(2, article(2).seq)
        assertEquals(5, story(origin).lastSeq)
        assertEquals(5, story(origin).sourceVersion)
    }

    @Test
    @DisplayName("다시 전달된 분리와 뒤의 분리보다 늦게 온 앞의 분리는 기사를 옮기지 않는다")
    fun ignoreReplayedAndEarlierSplit() = runBlocking {
        givenStory()
        service.apply(command(2))
        put(article(2).awaitSplit("split:other", now))

        assertEquals(0, service.apply(command(2)).movedCount)
        assertEquals(0, service.apply(command(2, splitAt = now.minusSeconds(60))).movedCount)

        assertTrue(article(2).awaitingSplit)
    }

    @Test
    @DisplayName("라운드가 이미 읽은 기사가 떠나면 초안을 버리고, 읽지 않은 기사만 떠나면 라운드를 이어 간다")
    fun discardDraftWhenReadArticleLeaves() = runBlocking {
        val opened = givenStory().openRound(stepSize = 2, now = now)
            .applyStep(AiTestFixture.summaryStep(throughSeq = 2, articleCount = 2), now)

        store.stories[origin] = opened
        service.apply(command(3))
        assertEquals(opened.round, story(origin).round)
        assertTrue(metrics.discardedDrafts.isEmpty())

        service.apply(command(2, splitAt = now.plusSeconds(1)))
        assertNull(story(origin).round)
        assertEquals(listOf(DraftDiscardReason.ARTICLE_MOVED), metrics.discardedDrafts)
        assertEquals(2, story(origin).pendingCount)
        assertEquals(now, story(origin).summaryDueAt)
    }

    @Test
    @DisplayName("같은 제목이라 요약하지 않는 기사는 옮기지 않는다")
    fun leaveRepeatedArticle() = runBlocking {
        givenStory()
        put(article(2).markRepeated())

        assertEquals(0, service.apply(command(2)).movedCount)
    }

    @Test
    @DisplayName("알리지 않은 제외 기사는 그 표시와 함께 옮기고, 도착한 story에 미요약 기사가 없으면 바로 알린다")
    fun moveUnnotifiedExclusion() = runBlocking {
        val excluded = article(givenStory(), 1).exclude(AiTestFixture.articleExclusion())
        put(excluded)
        store.stories[origin] = story(origin).openRound(stepSize = 4, now = now)
            .excludeArticle(excluded, PendingArticles(count = 3, oldestAttachedAt = now), now)

        service.apply(command(1))

        assertTrue(story(origin).unnotifiedExclusions.isEmpty())
        val event = serializer.serialized.single() as StoryArticlesExcludedEvent
        assertEquals(newStory.value, event.storyId)
        assertEquals(listOf(newsId(1)), event.articles.map { it.newsId })
        assertTrue(story(newStory).unnotifiedExclusions.isEmpty())
        assertEquals(1, store.outboxes.size)
    }

    @Test
    @DisplayName("미요약 기사가 모두 떠나 라운드가 열리지 않을 story의 제외 기사를 알린다")
    fun notifyWhenNothingLeft() = runBlocking {
        val excluded = article(givenStory(count = 2), 1).exclude(AiTestFixture.articleExclusion())
        put(excluded)
        val pending = PendingArticles(count = 1, oldestAttachedAt = now)
        store.stories[origin] = story(origin).openRound(stepSize = 2, now = now)
            .excludeArticle(excluded, pending, now)
            .restartRound(pending, now)
            .applyStep(AiTestFixture.summaryStep(throughSeq = 2, afterSeq = 0), now)

        service.apply(command(2))

        val event = serializer.serialized.single() as StoryArticlesExcludedEvent
        assertEquals(origin.value, event.storyId)
        assertEquals(2, event.cutSeq)
        assertEquals(0, event.pendingArticleCount)
        assertNull(story(origin).summaryDueAt)
    }

    @Test
    @DisplayName("사본이 없는 기사가 있으면 아무것도 옮기지 않고 재전달에 맡긴다")
    fun waitForMissingCopy() = runBlocking<Unit> {
        givenStory()

        assertFailsWith<StoryArticleNotRecordedException> { service.apply(command(1, 9)) }

        assertEquals(origin, article(1).storyId)
    }

    @Test
    @DisplayName("CAS 경합이 상한을 넘으면 예외로 올려 재전달에 맡긴다")
    fun conflictExhaustsRetries() = runBlocking<Unit> {
        givenStory()
        store.mergeResult = false

        assertFailsWith<StoryRecordConflictException> { service.apply(command(1)) }
    }

    private fun article(story: AiStory, seq: Long): AiStoryArticle {
        return store.articles.values.single { it.storyId == story.storyId && it.seq == seq }
    }
}
