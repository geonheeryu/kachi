package me.rgunny.kachi.ai.application.service.backlog

import java.time.Duration
import java.util.UUID
import kotlin.test.assertEquals
import kotlinx.coroutines.runBlocking
import me.rgunny.kachi.ai.domain.story.AiStoryArticle
import me.rgunny.kachi.ai.domain.story.ArticleExclusion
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
    private val service = MeasureStoryBacklogService(store, store, AiTestFixture.CLOCK)

    private fun newsId(index: Int): UUID = UUID.fromString("018f0000-0000-7000-8000-00000000070$index")

    private fun put(article: AiStoryArticle) {
        store.articles[article.newsId] = article
    }

    @Test
    @DisplayName("기다리는 것이 없으면 시각은 null이고 수는 0이다")
    fun measureNothing() = runBlocking {
        assertEquals(AiTestFixture.storyBacklog(measuredAt = NOW), service.measure())
    }

    @Test
    @DisplayName("격리된 story는 요약 대기와 예정 시각에서 빼고, 묶인 기사 수를 따로 센다")
    fun separateQuarantinedStory() = runBlocking {
        val pendingAt = NOW.minus(Duration.ofMinutes(20))
        val quarantinedAt = NOW.minus(Duration.ofHours(1))
        val held = AiTestFixture.aiStory(storyId = STORY_ID, attachedAt = NOW.minus(Duration.ofHours(5)))
            .accept(null, NOW, AiTestFixture.SCHEDULE, NOW)
        store.save(AiTestFixture.quarantined(held, quarantinedAt))
        val waiting = AiTestFixture.aiStory(storyId = OTHER_STORY_ID, attachedAt = pendingAt, now = pendingAt)
        store.save(waiting)

        val backlog = service.measure()

        assertEquals(pendingAt, backlog.oldestPendingAt)
        assertEquals(waiting.summaryDueAt, backlog.oldestDueSince)
        assertEquals(1, backlog.quarantinedCount)
        assertEquals(quarantinedAt, backlog.oldestQuarantinedAt)
        assertEquals(2, backlog.quarantinedPendingCount)
    }

    @Test
    @DisplayName("응답을 기다리는 분리 요청과 확인하지 않은 자동 제외를 가장 이른 시각과 함께 센다")
    fun measureArticlesWaitingForAnswer() = runBlocking {
        val earlier = NOW.minus(Duration.ofMinutes(5))
        put(AiTestFixture.storyArticle(newsId = newsId(1)).awaitSplit(AiTestFixture.SPLIT_REQUEST_ID, NOW))
        put(AiTestFixture.storyArticle(newsId = newsId(2), seq = 2).awaitSplit("other:2", earlier))
        put(AiTestFixture.storyArticle(newsId = newsId(3), seq = 3).exclude(AiTestFixture.articleExclusion(earlier)))
        put(AiTestFixture.storyArticle(newsId = newsId(4), seq = 4).exclude(ArticleExclusion.manual(NOW)))

        val backlog = service.measure()

        assertEquals(2, backlog.splitPendingCount)
        assertEquals(earlier, backlog.oldestSplitRequestedAt)
        assertEquals(1, backlog.unreviewedExclusionCount)
        assertEquals(earlier, backlog.oldestUnreviewedExclusionAt)
    }
}
