package me.rgunny.kachi.ai.adapter.outbound.outbox

import me.rgunny.kachi.ai.application.port.outbound.outbox.model.StoryQuarantinedEvent
import me.rgunny.kachi.ai.application.port.outbound.outbox.model.StorySplitRequestedEvent
import me.rgunny.kachi.ai.application.port.outbound.outbox.model.StorySummaryCreatedEvent
import me.rgunny.kachi.ai.domain.summary.StoryDevelopmentKind
import me.rgunny.kachi.ai.fixture.AiTestFixture
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import tools.jackson.databind.json.JsonMapper
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull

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
        val summary = AiTestFixture.storySummary(version = 2, developmentKind = StoryDevelopmentKind.NEW_STORY)
        val event = StorySplitRequestedEvent.from(summary)

        val payload = parse(serializer.serialize(event))

        assertEquals(setOf("schemaVersion", "requestId", "storyId", "newsIds", "requestedAt"), payload.keys)
        assertFalse(payload.containsKey("summaryId"))
        assertEquals(StorySplitRequestedEvent.SCHEMA_VERSION, payload["schemaVersion"])
        assertEquals(event.eventKey, payload["requestId"])
        assertEquals("split:${AiTestFixture.STORY_ID.value}:2", payload["requestId"])
        assertEquals(AiTestFixture.STORY_ID.value.toString(), payload["storyId"])
        assertEquals(listOf(AiTestFixture.NEWS_ID.toString()), payload["newsIds"])
        assertEquals("2026-06-03T00:00:00Z", payload["requestedAt"])
    }

    @Test
    @DisplayName("story 격리 이벤트를 schemaVersion 2 계약대로 직렬화한다")
    fun serializeStoryQuarantined() {
        val quarantine = AiTestFixture.storyQuarantine(consecutiveFailures = 3)
        val story = AiTestFixture.aiStory(keywords = listOf("NVIDIA", "GPU"), attachedAt = AiTestFixture.NOW.minusSeconds(60))
        val event = StoryQuarantinedEvent.from(quarantine, story)

        val payload = parse(serializer.serialize(event))

        assertEquals(setOf("schemaVersion", "quarantineId", "storyId", "reason", "keywords", "article",
            "pendingArticleCount", "oldestPendingAt", "excludedArticles", "quarantinedAt"), payload.keys)
        assertEquals(StoryQuarantinedEvent.SCHEMA_VERSION, payload["schemaVersion"])
        assertEquals(quarantine.id.value.toString(), payload["quarantineId"])
        assertEquals(AiTestFixture.STORY_ID.value.toString(), payload["storyId"])
        assertEquals("REPEATED_INPUT_FAILURE", payload["reason"])
        assertEquals(listOf("NVIDIA", "GPU"), payload["keywords"])
        assertNull(payload["article"])
        assertEquals(1, payload["pendingArticleCount"])
        assertEquals("2026-06-02T23:59:00Z", payload["oldestPendingAt"])
        assertEquals(emptyList<Any>(), payload["excludedArticles"])
        assertEquals("2026-06-03T00:00:00Z", payload["quarantinedAt"])
    }

    private fun parse(json: String): Map<*, *> {
        return jsonMapper.readValue(json, Map::class.java)
    }
}
