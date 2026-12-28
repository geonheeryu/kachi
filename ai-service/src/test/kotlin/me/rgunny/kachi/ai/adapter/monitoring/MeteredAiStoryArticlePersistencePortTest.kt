package me.rgunny.kachi.ai.adapter.monitoring

import io.micrometer.core.instrument.simple.SimpleMeterRegistry
import java.util.UUID
import kotlin.test.assertEquals
import kotlinx.coroutines.runBlocking
import me.rgunny.kachi.ai.application.port.outbound.story.model.RecordStoryArticleOutcome
import me.rgunny.kachi.ai.domain.story.AiStory
import me.rgunny.kachi.ai.domain.story.AiStoryArticle
import me.rgunny.kachi.ai.fake.InMemoryStoryStore
import me.rgunny.kachi.ai.fixture.AiTestFixture
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test

@DisplayName("MeteredAiStoryArticlePersistencePort")
class MeteredAiStoryArticlePersistencePortTest {

    private val registry = SimpleMeterRegistry()
    private val store = InMemoryStoryStore()
    private val port = MeteredAiStoryArticlePersistencePort(store, StoryArticleMetrics(registry))
    private val story: AiStory = AiTestFixture.aiStory()

    @Test
    @DisplayName("기록하기 전에도 두 결과의 counter가 0으로 있다")
    fun registerCountersAtZero() {
        assertEquals(mapOf("pending" to 0.0, "repeated" to 0.0), counts())
    }

    @Test
    @DisplayName("새로 저장한 기사를 요약할 기사와 같은 제목의 기사로 나눠 센다")
    fun countRecorded() = runBlocking {
        port.openStory(story, AiTestFixture.storyArticle(newsId = UUID.randomUUID()))
        attach(AiTestFixture.storyArticle(newsId = UUID.randomUUID()).markRepeated())

        assertEquals(mapOf("pending" to 1.0, "repeated" to 1.0), counts())
    }

    @Test
    @DisplayName("이미 있는 기사와 경합으로 저장하지 못한 기사는 세지 않는다")
    fun ignoreNotRecorded() = runBlocking {
        val article = AiTestFixture.storyArticle(newsId = UUID.randomUUID())
        store.stories[story.storyId] = story
        store.articles[article.newsId] = article

        val duplicated = attach(article)
        store.attachOutcomeOverride = RecordStoryArticleOutcome.STORY_CHANGED
        val changed = attach(AiTestFixture.storyArticle(newsId = UUID.randomUUID()))

        assertEquals(RecordStoryArticleOutcome.DUPLICATED, duplicated)
        assertEquals(RecordStoryArticleOutcome.STORY_CHANGED, changed)
        assertEquals(mapOf("pending" to 0.0, "repeated" to 0.0), counts())
    }

    private suspend fun attach(article: AiStoryArticle): RecordStoryArticleOutcome {
        return port.attach(article, story, expectedVersion = story.version)
    }

    private fun counts(): Map<String, Double> {
        return registry.get(AiMetricContract.STORY_ARTICLES).counters()
            .associate { it.id.getTag("result").orEmpty() to it.count() }
    }
}
