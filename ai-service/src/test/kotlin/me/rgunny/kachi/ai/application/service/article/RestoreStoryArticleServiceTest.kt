package me.rgunny.kachi.ai.application.service.article

import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotNull
import kotlin.test.assertTrue
import kotlinx.coroutines.runBlocking
import me.rgunny.kachi.ai.application.exception.StoryArticleNotExcludedException
import me.rgunny.kachi.ai.application.exception.StoryArticleNotFoundException
import me.rgunny.kachi.ai.application.exception.StoryRecordConflictException
import me.rgunny.kachi.ai.application.port.inbound.article.model.RestoreStoryArticleCommand
import me.rgunny.kachi.ai.application.service.story.MergedStoryResolver
import me.rgunny.kachi.ai.domain.story.AiStory
import me.rgunny.kachi.ai.domain.story.AiStoryArticle
import me.rgunny.kachi.ai.domain.story.AiStoryArticleStatus
import me.rgunny.kachi.ai.fake.InMemoryStoryStore
import me.rgunny.kachi.ai.fake.RecordingStorySummaryMetrics
import me.rgunny.kachi.ai.fixture.AiTestFixture
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test

@DisplayName("RestoreStoryArticleService")
class RestoreStoryArticleServiceTest {

    private val now = AiTestFixture.NOW
    private val store = InMemoryStoryStore()
    private val metrics = RecordingStorySummaryMetrics()
    private val service = RestoreStoryArticleService(
        aiStoryPersistencePort = store,
        storyArticleFinder = StoryArticleFinder(store, store),
        mergedStoryResolver = MergedStoryResolver(store),
        metrics = metrics,
        schedule = AiTestFixture.SCHEDULE,
        clock = AiTestFixture.CLOCK
    )
    private val command = RestoreStoryArticleCommand(AiTestFixture.NEWS_ID)
    private val excluded = AiTestFixture.storyArticle().exclude(AiTestFixture.articleExclusion())

    private fun put(story: AiStory, article: AiStoryArticle) {
        store.stories[story.storyId] = story
        store.articles[article.newsId] = article
    }

    @Test
    @DisplayName("요약이 지나간 제외 기사를 새 일련번호의 미요약으로 되돌리고 예정 시각을 잡는다")
    fun restoreBelowWatermark() = runBlocking {
        val summarized = AiTestFixture.summarized(AiTestFixture.aiStory())
        put(summarized, excluded)

        val restored = service.restore(command)

        assertEquals(2, restored.seq)
        assertEquals(AiStoryArticleStatus.ACTIVE, restored.status)
        val story = store.stories.getValue(AiTestFixture.STORY_ID)
        assertEquals(1, story.pendingCount)
        assertNotNull(story.summaryDueAt)
        assertTrue(story.isPending(store.articles.getValue(AiTestFixture.NEWS_ID)))
        assertEquals(1, metrics.restorations)
    }

    @Test
    @DisplayName("흡수된 story의 기사는 흡수 체인 끝의 story로 되돌린다")
    fun restoreToAbsorbingStory() = runBlocking {
        put(AiTestFixture.aiStory().mergeInto(AiTestFixture.OTHER_STORY_ID, now), excluded)
        store.stories[AiTestFixture.OTHER_STORY_ID] = AiTestFixture.aiStory(storyId = AiTestFixture.OTHER_STORY_ID)

        val restored = service.restore(command)

        assertEquals(AiTestFixture.OTHER_STORY_ID, restored.storyId)
        assertEquals(2, restored.seq)
        assertEquals(2, store.stories.getValue(AiTestFixture.OTHER_STORY_ID).pendingCount)
    }

    @Test
    @DisplayName("기사가 없거나 제외되지 않았으면 되돌리지 않는다")
    fun rejectNotExcluded() = runBlocking<Unit> {
        assertFailsWith<StoryArticleNotFoundException> { service.restore(command) }

        put(AiTestFixture.aiStory(), AiTestFixture.storyArticle())
        assertFailsWith<StoryArticleNotExcludedException> { service.restore(command) }
    }

    @Test
    @DisplayName("저장이 세 번 이어서 경합에 지면 실패한다")
    fun failAfterConflicts() = runBlocking<Unit> {
        put(AiTestFixture.aiStory(), excluded)
        store.mergeResult = false

        assertFailsWith<StoryRecordConflictException> { service.restore(command) }
    }
}
