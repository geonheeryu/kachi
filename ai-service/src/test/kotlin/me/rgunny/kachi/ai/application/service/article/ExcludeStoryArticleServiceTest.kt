package me.rgunny.kachi.ai.application.service.article

import java.util.UUID
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue
import kotlinx.coroutines.runBlocking
import me.rgunny.kachi.ai.application.exception.StoryArticleNotExcludableException
import me.rgunny.kachi.ai.application.exception.StoryRecordConflictException
import me.rgunny.kachi.ai.application.port.inbound.article.model.ExcludeStoryArticleCommand
import me.rgunny.kachi.ai.application.port.outbound.outbox.model.StoryArticlesExcludedEvent
import me.rgunny.kachi.ai.application.port.outbound.summary.model.DraftDiscardReason
import me.rgunny.kachi.ai.application.service.story.ExcludedArticleNotifier
import me.rgunny.kachi.ai.domain.story.AiStoryArticle
import me.rgunny.kachi.ai.domain.story.AiStoryArticleStatus
import me.rgunny.kachi.ai.domain.story.ArticleExclusion
import me.rgunny.kachi.ai.domain.story.ArticleExclusionReason
import me.rgunny.kachi.ai.domain.story.PendingArticles
import me.rgunny.kachi.ai.fake.FakeAiOutboxEventSerializer
import me.rgunny.kachi.ai.fake.InMemoryStoryStore
import me.rgunny.kachi.ai.fake.RecordingStorySummaryMetrics
import me.rgunny.kachi.ai.fixture.AiTestFixture
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test

@DisplayName("ExcludeStoryArticleService")
class ExcludeStoryArticleServiceTest {

    private val now = AiTestFixture.NOW
    private val otherNewsId = UUID.fromString("018f0000-0000-7000-8000-000000000402")
    private val store = InMemoryStoryStore()
    private val metrics = RecordingStorySummaryMetrics()
    private val serializer = FakeAiOutboxEventSerializer()
    private val service = ExcludeStoryArticleService(
        aiStoryPersistencePort = store,
        aiStoryArticlePersistencePort = store,
        storyArticleFinder = StoryArticleFinder(store, store),
        excludedArticleNotifier = ExcludedArticleNotifier(store, serializer),
        metrics = metrics,
        schedule = AiTestFixture.SCHEDULE,
        clock = AiTestFixture.CLOCK
    )
    private val command = ExcludeStoryArticleCommand(AiTestFixture.NEWS_ID)

    private fun put(article: AiStoryArticle) {
        store.articles[article.newsId] = article
    }

    @Test
    @DisplayName("요약을 기다리는 기사를 확인된 수동 제외로 빼고 알리지 않는다")
    fun excludePending() = runBlocking {
        store.stories[AiTestFixture.STORY_ID] = AiTestFixture.aiStory().accept(null, now, AiTestFixture.SCHEDULE, now)
        put(AiTestFixture.storyArticle())
        put(AiTestFixture.storyArticle(newsId = otherNewsId, seq = 2))

        val excluded = service.exclude(command)

        assertEquals(ArticleExclusion.manual(now), excluded.exclusion)
        assertEquals(listOf(ArticleExclusionReason.MANUAL), metrics.exclusions)
        assertTrue(metrics.discardedDrafts.isEmpty())
        assertEquals(1, store.stories.getValue(AiTestFixture.STORY_ID).pendingCount)
        assertTrue(store.outboxes.isEmpty())
    }

    @Test
    @DisplayName("남은 미요약이 없어지면 알리지 않은 자동 제외만 바로 알린다")
    fun notifyAutomaticExclusions() = runBlocking {
        val auto = AiTestFixture.storyArticle(newsId = otherNewsId, seq = 1).exclude(AiTestFixture.articleExclusion())
        val manual = AiTestFixture.storyArticle(seq = 2)
        put(auto)
        put(manual)
        val pending = PendingArticles(count = 1, oldestAttachedAt = now)
        store.stories[AiTestFixture.STORY_ID] = AiTestFixture.aiStory()
            .accept(null, now, AiTestFixture.SCHEDULE, now)
            .openRound(stepSize = 4, now = now)
            .excludeArticle(auto, pending, now)
            .let { it.moveOut(listOf(AiTestFixture.storyArticle(seq = 1)), pending, null, AiTestFixture.SCHEDULE, now) }

        service.exclude(command)

        val event = serializer.serialized.single() as StoryArticlesExcludedEvent
        assertEquals(listOf(otherNewsId), event.articles.map { it.newsId })
        assertEquals(1, store.outboxes.size)
        assertTrue(store.stories.getValue(AiTestFixture.STORY_ID).unnotifiedExclusions.isEmpty())
    }

    @Test
    @DisplayName("기사와 story를 읽는 사이 병합이 끝나면 옮긴 기사부터 다시 읽어 빼고, 거듭 어긋나면 경합으로 끝낸다")
    fun retryWhenStoryMerged() = runBlocking<Unit> {
        store.stories[AiTestFixture.STORY_ID] = AiTestFixture.aiStory().mergeInto(AiTestFixture.OTHER_STORY_ID, now)
        store.stories[AiTestFixture.OTHER_STORY_ID] = AiTestFixture.aiStory(storyId = AiTestFixture.OTHER_STORY_ID)
        put(AiTestFixture.storyArticle())
        assertFailsWith<StoryRecordConflictException> { service.exclude(command) }

        store.beforeFindStory = { put(AiTestFixture.storyArticle(storyId = AiTestFixture.OTHER_STORY_ID)) }
        val excluded = service.exclude(command)

        assertEquals(AiTestFixture.OTHER_STORY_ID, excluded.storyId)
        assertEquals(0, store.stories.getValue(AiTestFixture.OTHER_STORY_ID).pendingCount)
    }

    @Test
    @DisplayName("초안에 실은 기사를 빼면 버린 초안을 세고, 싣지 않은 기사만 빼면 세지 않는다")
    fun countDiscardedDraft() = runBlocking {
        store.stories[AiTestFixture.STORY_ID] = AiTestFixture.aiStory().accept(null, now, AiTestFixture.SCHEDULE, now)
            .openRound(stepSize = 1, now = now)
            .applyStep(AiTestFixture.summaryStep(throughSeq = 1), now)
        put(AiTestFixture.storyArticle(seq = 2))
        put(AiTestFixture.storyArticle(newsId = otherNewsId, seq = 1))

        service.exclude(command)
        assertTrue(metrics.discardedDrafts.isEmpty())

        service.exclude(ExcludeStoryArticleCommand(otherNewsId))
        assertEquals(listOf(DraftDiscardReason.ARTICLE_EXCLUDED), metrics.discardedDrafts)
    }

    @Test
    @DisplayName("이미 요약했거나 제외한 기사는 뺄 수 없다")
    fun rejectNotPending() = runBlocking<Unit> {
        store.stories[AiTestFixture.STORY_ID] = AiTestFixture.summarized(AiTestFixture.aiStory())
        put(AiTestFixture.storyArticle())
        assertFailsWith<StoryArticleNotExcludableException> { service.exclude(command) }

        store.stories[AiTestFixture.STORY_ID] = AiTestFixture.aiStory()
        put(AiTestFixture.storyArticle().exclude(AiTestFixture.articleExclusion()))
        assertFailsWith<StoryArticleNotExcludableException> { service.exclude(command) }
        assertEquals(AiStoryArticleStatus.EXCLUDED, store.articles.getValue(AiTestFixture.NEWS_ID).status)
    }
}
