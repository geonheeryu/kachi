package me.rgunny.kachi.ai.application.service.article

import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlinx.coroutines.runBlocking
import me.rgunny.kachi.ai.application.exception.StoryArticleNotExcludedException
import me.rgunny.kachi.ai.application.port.inbound.article.model.AcknowledgeArticleExclusionCommand
import me.rgunny.kachi.ai.domain.story.AiStoryArticleStatus
import me.rgunny.kachi.ai.fake.InMemoryStoryStore
import me.rgunny.kachi.ai.fixture.AiTestFixture
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test

@DisplayName("AcknowledgeArticleExclusionService")
class AcknowledgeArticleExclusionServiceTest {

    private val store = InMemoryStoryStore()
    private val service = AcknowledgeArticleExclusionService(
        aiStoryPersistencePort = store,
        storyArticleFinder = StoryArticleFinder(store, store),
        clock = AiTestFixture.CLOCK
    )
    private val command = AcknowledgeArticleExclusionCommand(AiTestFixture.NEWS_ID)

    @Test
    @DisplayName("확인한 시각을 남기고 기사는 제외된 채로 둔다")
    fun acknowledge() = runBlocking {
        val excluded = AiTestFixture.storyArticle().exclude(AiTestFixture.articleExclusion())
        store.articles[excluded.newsId] = excluded

        service.acknowledge(command)

        val stored = store.articles.getValue(excluded.newsId)
        assertEquals(AiTestFixture.NOW, stored.exclusion?.acknowledgedAt)
        assertEquals(AiStoryArticleStatus.EXCLUDED, stored.status)
    }

    @Test
    @DisplayName("제외되지 않은 기사는 확인할 수 없다")
    fun rejectNotExcluded() = runBlocking<Unit> {
        store.articles[AiTestFixture.NEWS_ID] = AiTestFixture.storyArticle()

        assertFailsWith<StoryArticleNotExcludedException> { service.acknowledge(command) }
    }
}
