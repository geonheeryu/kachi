package me.rgunny.kachi.ai.adapter.outbound.outbox

import java.util.UUID
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import me.rgunny.kachi.ai.application.port.outbound.outbox.model.StoryArticlesExcludedEvent
import me.rgunny.kachi.ai.application.port.outbound.outbox.model.StoryQuarantinedEvent
import me.rgunny.kachi.ai.application.port.outbound.outbox.model.StorySplitRequestedEvent
import me.rgunny.kachi.ai.application.port.outbound.outbox.model.StorySummaryCreatedEvent
import me.rgunny.kachi.ai.domain.quarantine.StoryQuarantine
import me.rgunny.kachi.ai.domain.story.ArticleExclusion
import me.rgunny.kachi.ai.fixture.AiTestFixture
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import tools.jackson.databind.json.JsonMapper

/**
 * payload 형식을 발행 계약으로 고정하는 테스트.
 *
 * outbox 행의 키(type, eventKey, partitionKey)는 payload에 들어가지 않는다.
 */
@DisplayName("JacksonAiOutboxEventSerializer")
class JacksonAiOutboxEventSerializerTest {
    private val jsonMapper = JsonMapper.builder().build()
    private val serializer = JacksonAiOutboxEventSerializer(jsonMapper)

    @Test
    @DisplayName("story 요약 생성 이벤트를 schemaVersion 2 계약대로 직렬화한다")
    fun serializeStorySummaryCreated() {
        val summary = AiTestFixture.storySummary(version = 2, keywords = listOf("NVIDIA", "GPU"), sourceNewsCount = 4)
        val event = StorySummaryCreatedEvent.from(summary, earliestCollectedAt = AiTestFixture.NOW.minusSeconds(60))

        val payload = parse(serializer.serialize(event))

        assertEquals(setOf("schemaVersion", "summaryId", "storyId", "version", "keywords", "developmentKind",
            "title", "content", "sentiment", "sourceNewsCount", "provider", "model", "promptVersion",
            "earliestCollectedAt", "createdAt"), payload.keys)
        assertEquals(StorySummaryCreatedEvent.SCHEMA_VERSION, payload["schemaVersion"])
        assertEquals(summary.id.value.toString(), payload["summaryId"])
        assertEquals(AiTestFixture.STORY_ID.value.toString(), payload["storyId"])
        assertEquals(2, payload["version"])
        assertEquals(listOf("NVIDIA", "GPU"), payload["keywords"])
        assertEquals("DEVELOPMENT", payload["developmentKind"])
        assertEquals(summary.title, payload["title"])
        assertEquals(summary.content, payload["content"])
        assertEquals("NEUTRAL", payload["sentiment"])
        assertEquals(4, payload["sourceNewsCount"])
        assertEquals(AiTestFixture.PROVIDER.code, payload["provider"])
        assertEquals(AiTestFixture.MODEL, payload["model"])
        assertEquals(AiTestFixture.STORY_SUMMARY_PROMPT_VERSION.value, payload["promptVersion"])
        assertEquals("2026-06-02T23:59:00Z", payload["earliestCollectedAt"])
        assertEquals("2026-06-03T00:00:00Z", payload["createdAt"])
    }

    @Test
    @DisplayName("분리 요청 이벤트를 schemaVersion 2 계약대로 직렬화하고 summaryId를 싣지 않는다")
    fun serializeStorySplitRequested() {
        val event = StorySplitRequestedEvent(
            storyId = AiTestFixture.STORY_ID.value,
            firstSeq = 7,
            newsIds = listOf(AiTestFixture.NEWS_ID),
            requestedAt = AiTestFixture.NOW
        )

        val payload = parse(serializer.serialize(event))

        assertEquals(setOf("schemaVersion", "requestId", "storyId", "newsIds", "requestedAt"), payload.keys)
        assertFalse(payload.containsKey("summaryId"))
        assertEquals(StorySplitRequestedEvent.SCHEMA_VERSION, payload["schemaVersion"])
        assertEquals(event.eventKey, payload["requestId"])
        assertEquals("split:${AiTestFixture.STORY_ID.value}:7", payload["requestId"])
        assertEquals(AiTestFixture.STORY_ID.value.toString(), payload["storyId"])
        assertEquals(listOf(AiTestFixture.NEWS_ID.toString()), payload["newsIds"])
        assertEquals("2026-06-03T00:00:00Z", payload["requestedAt"])
    }

    @Test
    @DisplayName("기사 제외 이벤트를 schemaVersion 1 계약대로 직렬화한다")
    fun serializeStoryArticlesExcluded() {
        val excluded = AiTestFixture.storyArticle().exclude(AiTestFixture.articleExclusion())
        val event = StoryArticlesExcludedEvent.from(
            story = AiTestFixture.aiStory(),
            cutSeq = 7,
            articles = listOf(excluded),
            occurredAt = AiTestFixture.NOW
        )

        val payload = parse(serializer.serialize(event))

        assertEquals(setOf("schemaVersion", "storyId", "cutSeq", "keywords", "articles", "pendingArticleCount",
            "occurredAt"), payload.keys)
        assertEquals(StoryArticlesExcludedEvent.SCHEMA_VERSION, payload["schemaVersion"])
        assertEquals(AiTestFixture.STORY_ID.value.toString(), payload["storyId"])
        assertEquals(7, payload["cutSeq"])
        assertEquals(1, payload["pendingArticleCount"])
        assertEquals("2026-06-03T00:00:00Z", payload["occurredAt"])
        val article = (payload["articles"] as List<*>).single() as Map<*, *>
        assertEquals(excluded.newsId.toString(), article["newsId"])
        assertEquals("INPUT_FAILURE", article["reason"])
    }

    @Test
    @DisplayName("관리자가 뺀 기사는 이벤트에 실을 수 없다")
    fun rejectManualExclusion() {
        val excluded = AiTestFixture.storyArticle().exclude(ArticleExclusion.manual(AiTestFixture.NOW))
        val event = StoryArticlesExcludedEvent.from(AiTestFixture.aiStory(), 7, listOf(excluded), AiTestFixture.NOW)

        assertFailsWith<IllegalStateException> { serializer.serialize(event) }
    }

    @Test
    @DisplayName("story 격리 이벤트를 schemaVersion 2 계약대로 직렬화한다")
    fun serializeStoryQuarantined() {
        val article = AiTestFixture.storyArticle()
        val excluded = AiTestFixture.storyArticle(newsId = UUID.randomUUID()).exclude(AiTestFixture.articleExclusion())
        val quarantine = AiTestFixture.storyQuarantine(excludedNewsIds = listOf(excluded.newsId))
        val story = AiTestFixture.aiStory(keywords = listOf("NVIDIA", "GPU"), attachedAt = AiTestFixture.NOW.minusSeconds(60))
        val event = StoryQuarantinedEvent.from(quarantine, story, article, listOf(excluded))

        val payload = parse(serializer.serialize(event))

        val attempt = mapOf("model" to "ollama/qwen3.5:9b", "failureCode" to "LLM_INVALID_RESPONSE", "httpStatus" to 200)
        assertEquals(setOf("schemaVersion", "quarantineId", "storyId", "reason", "keywords", "article",
            "pendingArticleCount", "oldestPendingAt", "excludedArticles", "quarantinedAt"), payload.keys)
        assertEquals(StoryQuarantinedEvent.SCHEMA_VERSION, payload["schemaVersion"])
        assertEquals(quarantine.id.value.toString(), payload["quarantineId"])
        assertEquals(AiTestFixture.STORY_ID.value.toString(), payload["storyId"])
        assertEquals("REPEATED_INPUT_FAILURE", payload["reason"])
        assertEquals(listOf("NVIDIA", "GPU"), payload["keywords"])
        assertEquals(
            mapOf("newsId" to article.newsId.toString(), "title" to article.title, "source" to article.source,
                "url" to article.url, "attempts" to listOf(attempt)),
            payload["article"]
        )
        assertEquals(1, payload["pendingArticleCount"])
        assertEquals("2026-06-02T23:59:00Z", payload["oldestPendingAt"])
        assertEquals(
            listOf(
                mapOf("newsId" to excluded.newsId.toString(), "title" to excluded.title, "source" to excluded.source,
                    "url" to excluded.url, "reason" to "INPUT_FAILURE", "excludedAt" to "2026-06-03T00:00:00Z",
                    "attempts" to listOf(attempt))
            ),
            payload["excludedArticles"]
        )
        assertEquals("2026-06-03T00:00:00Z", payload["quarantinedAt"])
    }

    @Test
    @DisplayName("기사 수가 어긋난 격리는 그 사유로 싣고 원인 기사가 없다")
    fun serializeInconsistentRound() {
        val quarantine = StoryQuarantine.ofInconsistentRound(AiTestFixture.STORY_ID, emptyList(), AiTestFixture.NOW)
        val event = StoryQuarantinedEvent.from(quarantine, AiTestFixture.aiStory(), null, emptyList())

        val payload = parse(serializer.serialize(event))

        assertEquals("ROUND_INCONSISTENT", payload["reason"])
        assertNull(payload["article"])
    }

    private fun parse(json: String): Map<*, *> {
        return jsonMapper.readValue(json, Map::class.java)
    }
}
