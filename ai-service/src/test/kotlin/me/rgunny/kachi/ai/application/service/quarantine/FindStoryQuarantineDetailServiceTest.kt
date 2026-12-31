package me.rgunny.kachi.ai.application.service.quarantine

import java.util.UUID
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlinx.coroutines.runBlocking
import me.rgunny.kachi.ai.application.exception.StoryQuarantineNotFoundException
import me.rgunny.kachi.ai.application.port.inbound.quarantine.model.FindStoryQuarantineDetailQuery
import me.rgunny.kachi.ai.domain.story.PendingArticles
import me.rgunny.kachi.ai.fake.FakeStoryQuarantinePersistencePort
import me.rgunny.kachi.ai.fake.InMemoryStoryStore
import me.rgunny.kachi.ai.fixture.AiTestFixture
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test

@DisplayName("FindStoryQuarantineDetailService")
class FindStoryQuarantineDetailServiceTest {

    private val now = AiTestFixture.NOW
    private val store = InMemoryStoryStore()
    private val port = FakeStoryQuarantinePersistencePort(store)
    private val service = FindStoryQuarantineDetailService(port, store, store)
    private val query = FindStoryQuarantineDetailQuery(AiTestFixture.STORY_ID)
    private val excludedId = UUID.fromString("018f0000-0000-7000-8000-000000000402")

    @Test
    @DisplayName("가장 최근 격리의 시도와 원인 기사, 제외한 기사, 요약을 기다리는 기사를 함께 돌려준다")
    fun findDetail() = runBlocking {
        val excluded = AiTestFixture.storyArticle(newsId = excludedId, seq = 1).exclude(AiTestFixture.articleExclusion())
        val cause = AiTestFixture.storyArticle(seq = 2)
        listOf(excluded, cause).forEach { store.articles[it.newsId] = it }
        store.stories[AiTestFixture.STORY_ID] = AiTestFixture.aiStory()
            .accept(null, now, AiTestFixture.SCHEDULE, now)
            .quarantine(PendingArticles(count = 1, oldestAttachedAt = now), now)
        port.put(AiTestFixture.storyQuarantine(quarantinedAt = now.minusSeconds(60)).release(now))
        val latest = AiTestFixture.storyQuarantine(excludedNewsIds = listOf(excludedId))
        port.put(latest)

        val detail = service.find(query)

        assertEquals(latest.id, detail.quarantine.id)
        assertEquals(latest.attempts, detail.attempts)
        assertEquals(cause.newsId, detail.article?.newsId)
        assertEquals(listOf(excludedId), detail.excludedArticles.map { it.newsId })
        assertEquals(1, detail.pendingCount)
        assertEquals(listOf(cause.newsId), detail.pendingArticles.map { it.newsId })
    }

    @Test
    @DisplayName("격리한 적이 없는 story면 찾지 못한다")
    fun rejectMissing() = runBlocking<Unit> {
        assertFailsWith<StoryQuarantineNotFoundException> { service.find(query) }
    }
}
