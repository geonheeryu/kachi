package me.rgunny.kachi.ai

import io.micrometer.core.instrument.MeterRegistry
import java.time.Duration
import java.time.Instant
import java.util.UUID
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import me.rgunny.kachi.ai.adapter.inbound.scheduler.AiStoryBacklogScheduler
import me.rgunny.kachi.ai.adapter.monitoring.AiMetricContract
import me.rgunny.kachi.ai.adapter.outbound.persistence.outbox.AiOutboxMongoDocument
import me.rgunny.kachi.ai.adapter.outbound.persistence.quarantine.StoryQuarantineMongoDocument
import me.rgunny.kachi.ai.adapter.outbound.persistence.story.AiStoryArticleMongoDocument
import me.rgunny.kachi.ai.adapter.outbound.persistence.story.AiStoryMongoDocument
import me.rgunny.kachi.ai.adapter.outbound.persistence.summary.StorySummaryMongoDocument
import me.rgunny.kachi.ai.application.port.inbound.outbox.RelayAiOutboxUseCase
import me.rgunny.kachi.ai.application.port.inbound.summary.SummarizeDueStoryUseCase
import me.rgunny.kachi.ai.application.port.inbound.summary.model.StorySummaryOutcome
import me.rgunny.kachi.ai.application.port.outbound.llm.LlmProviderAdminPort
import me.rgunny.kachi.ai.application.port.outbound.llm.LlmProviderPort
import me.rgunny.kachi.ai.application.port.outbound.outbox.AiOutboxEventSerializer
import me.rgunny.kachi.ai.application.port.outbound.outbox.model.StorySummaryCreatedEvent
import me.rgunny.kachi.ai.contract.AiStorySplitRequestedEvent
import me.rgunny.kachi.ai.contract.AiSummaryCreatedEvent
import me.rgunny.kachi.ai.domain.llm.LlmModel
import me.rgunny.kachi.ai.domain.outbox.AiOutboxClaim
import me.rgunny.kachi.ai.domain.outbox.AiOutboxStatus
import me.rgunny.kachi.ai.domain.story.AiStoryArticleStatus
import me.rgunny.kachi.ai.domain.story.StoryId
import me.rgunny.kachi.ai.fixture.AiTestFixture
import me.rgunny.kachi.ai.support.AiOutboxCollection
import me.rgunny.kachi.ai.support.TestLlmServer
import me.rgunny.kachi.story.contract.StoryArticleAttachedEvent
import me.rgunny.kachi.story.contract.StoryArticleSource
import me.rgunny.kachi.story.contract.StoryMergedEvent
import me.rgunny.kachi.story.contract.StorySplitEvent
import me.rgunny.kachi.story.contract.StorySplitRejectedEvent
import me.rgunny.kachi.story.contract.StorySplitRejectionReason
import org.apache.kafka.clients.consumer.ConsumerConfig
import org.apache.kafka.clients.consumer.ConsumerRecord
import org.apache.kafka.clients.consumer.KafkaConsumer
import org.apache.kafka.common.serialization.StringDeserializer
import org.junit.jupiter.api.AfterAll
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.context.annotation.Import
import org.springframework.data.mongodb.core.ReactiveMongoTemplate
import org.springframework.data.mongodb.core.query.Criteria
import org.springframework.data.mongodb.core.query.Query
import org.springframework.data.mongodb.core.query.Update
import org.springframework.kafka.core.KafkaTemplate
import org.springframework.test.context.ActiveProfiles
import org.springframework.test.context.DynamicPropertyRegistry
import org.springframework.test.context.DynamicPropertySource
import org.testcontainers.kafka.KafkaContainer
import tools.jackson.databind.json.JsonMapper

/**
 * story 이벤트의 소비와 사본 기록, story 요약, outbox의 relay 발행을 Mongo replica set과 Kafka 컨테이너로 확인하는 통합 테스트.
 */
@ActiveProfiles("test")
@SpringBootTest(
    properties = [
        "kachi.ai.events.enabled=true",
        "kachi.ai.outbox.relay.enabled=true",
        "kachi.ai.outbox.relay.initial-delay=1h"
    ]
)
@Import(AiServiceTestContainersConfig::class)
class AiStoryEventIntegrationTest {

    @Autowired
    private lateinit var relayUseCase: RelayAiOutboxUseCase

    @Autowired
    private lateinit var summarizeUseCase: SummarizeDueStoryUseCase

    @Autowired
    private lateinit var providerAdmin: LlmProviderAdminPort

    @Autowired
    private lateinit var llmProviderPort: LlmProviderPort

    @Autowired
    private lateinit var mongoTemplate: ReactiveMongoTemplate

    @Autowired
    private lateinit var kafkaContainer: KafkaContainer

    @Autowired
    private lateinit var kafkaTemplate: KafkaTemplate<String, String>

    @Autowired
    private lateinit var jsonMapper: JsonMapper

    @Autowired
    private lateinit var serializer: AiOutboxEventSerializer

    @Autowired
    private lateinit var meterRegistry: MeterRegistry

    @Autowired
    private lateinit var backlogScheduler: AiStoryBacklogScheduler

    private val outboxCollection by lazy { AiOutboxCollection(mongoTemplate) }

    @BeforeEach
    fun resetState() {
        llm.reset()
        providerAdmin.reset(MODEL)
        listOf(
            AiOutboxMongoDocument::class.java,
            AiStoryMongoDocument::class.java,
            AiStoryArticleMongoDocument::class.java,
            StorySummaryMongoDocument::class.java,
            StoryQuarantineMongoDocument::class.java
        ).forEach { mongoTemplate.remove(it).all().block() }
    }

    @Test
    @DisplayName("LLM을 HTTP로 부른 뒤에도 HTTP client 지표를 내지 않는다")
    fun exposeNoHttpClientMetrics() = runBlocking {
        llm.enqueueStorySummary()

        llmProviderPort.summarizeStory(
            keywords = listOf(AiTestFixture.keyword()),
            previousSummary = null,
            articles = listOf(AiTestFixture.storySummaryArticle())
        )

        assertEquals(1, llm.requests.size)
        assertTrue(meterRegistry.meters.none { it.id.name.startsWith("http.client") })
    }

    @Test
    @DisplayName("측정 작업은 격리된 story의 수를 내고 요약 대기에서는 그 story를 뺀다")
    fun measureStoryBacklog() = runBlocking {
        val quarantinedId = StoryId.of(UUID.randomUUID())
        val quarantinedAt = AiTestFixture.NOW.minus(Duration.ofHours(2))
        val oldestPendingAt = AiTestFixture.NOW.minus(Duration.ofHours(1))
        mongoTemplate.save(
            StoryQuarantineMongoDocument.fromDomain(
                AiTestFixture.storyQuarantine(storyId = quarantinedId, quarantinedAt = quarantinedAt)
            )
        ).block()
        listOf(quarantinedId to AiTestFixture.NOW.minus(Duration.ofHours(5)), StoryId.of(UUID.randomUUID()) to oldestPendingAt)
            .forEach { (storyId, attachedAt) ->
                val story = AiTestFixture.aiStory(storyId = storyId, attachedAt = attachedAt, now = AiTestFixture.NOW)
                val saved = if (storyId == quarantinedId) AiTestFixture.quarantined(story, quarantinedAt) else story
                mongoTemplate.save(AiStoryMongoDocument.fromDomain(saved)).block()
            }

        backlogScheduler.measure()

        assertEquals(1.0, gauge(AiMetricContract.STORY_QUARANTINE_COUNT))
        // 경과 시간을 측정한 시각에서 빼서 구한 원래 시각(측정과 조회 사이의 차이는 허용 오차)
        val measuredAt = gauge(AiMetricContract.STORY_BACKLOG_LAST_SUCCESS_TIMESTAMP)
        assertEquals(
            quarantinedAt.epochSecond.toDouble(),
            measuredAt - gauge(AiMetricContract.STORY_QUARANTINE_OLDEST_AGE),
            AGE_TOLERANCE_SECONDS
        )
        assertEquals(
            oldestPendingAt.epochSecond.toDouble(),
            measuredAt - gauge(AiMetricContract.STORY_PENDING_OLDEST_AGE),
            AGE_TOLERANCE_SECONDS
        )
    }

    @Test
    @DisplayName("소비한 기사는 미요약으로 쌓이고 병합 이벤트가 흡수한 story로 옮긴다")
    fun recordArticlesAndMerge() = runBlocking {
        val absorbing = UUID.randomUUID()
        val absorbed = UUID.randomUUID()

        publishAttached(absorbing, count = 2, keywords = listOf("nvidia"))
        publishAttached(absorbed, count = 2, keywords = listOf("gpu"))
        awaitCondition("두 story의 기사 4건 소비") {
            mongoTemplate.findAll(AiStoryArticleMongoDocument::class.java).collectList().block()!!.size == 4
        }

        kafkaTemplate.send(
            AiTestFixture.EVENT_TOPIC_STORY_MERGED,
            absorbing.toString(),
            jsonMapper.writeValueAsString(
                StoryMergedEvent(
                    storyId = absorbing.toString(),
                    mergedStoryId = absorbed.toString(),
                    storyVersion = 5,
                    storyKeywords = listOf("gpu", "nvidia"),
                    storyArticleCount = 4,
                    mergedAt = Instant.now()
                )
            )
        ).get()

        awaitCondition("병합 반영") { storyOf(absorbed)?.mergedInto == absorbing }
        val merged = storyOf(absorbing)!!
        assertEquals(4, merged.pendingCount)
        assertEquals(setOf("nvidia", "gpu"), merged.keywords.toSet())
    }

    @Test
    @DisplayName("소비한 기사를 요약해 계약대로 발행하고, 다른 사건으로 판정한 기사는 분리를 요청해 거절되면 되돌린다")
    fun summarizeAndRequestSplit() = runBlocking {
        val storyId = UUID.randomUUID()
        llm.enqueueStorySummary(title = "NVIDIA 사건 요약")
        publishAttached(storyId, count = 3, keywords = listOf("nvidia", "gpu"))
        awaitCondition("기사 3건 소비") { articlesOf(storyId).size == 3 }

        assertEquals(StorySummaryOutcome.VERSION_CREATED, summarizeUseCase.summarizeNext()?.outcome)
        assertNull(summarizeUseCase.summarizeNext())
        assertEquals(1, llm.requests.size)

        publishAttached(storyId, count = 1, keywords = listOf("nvidia", "gpu"), startIndex = 3)
        awaitCondition("네 번째 기사 소비") { articlesOf(storyId).size == 4 }
        // 대기 상한이 지난 상태
        mongoTemplate.updateFirst(
            Query(Criteria.where("_id").`is`(storyId)),
            Update.update("summaryDueAt", AiTestFixture.NOW),
            AiStoryMongoDocument::class.java
        ).block()
        llm.enqueueStorySummary(developmentKind = "NEW_STORY")
        assertEquals(StorySummaryOutcome.CLOSED_WITHOUT_VERSION, summarizeUseCase.summarizeNext()?.outcome)

        assertEquals(2, relayUseCase.relay().published)
        val created = jsonMapper.readValue(
            recordsOf(AiTestFixture.EVENT_TOPIC_SUMMARY_CREATED, key = storyId.toString(), expected = 1).single().value(),
            AiSummaryCreatedEvent::class.java
        )
        assertEquals(listOf(1L, 3L), listOf(created.version, created.sourceNewsCount.toLong()))
        assertEquals("NVIDIA 사건 요약", created.title)
        assertEquals(AiTestFixture.NOW, created.earliestCollectedAt)
        val request = jsonMapper.readValue(
            recordsOf(AiTestFixture.EVENT_TOPIC_STORY_SPLIT_REQUESTED, key = storyId.toString(), expected = 1).single().value(),
            AiStorySplitRequestedEvent::class.java
        )
        val fourth = articlesOf(storyId).single { it.seq == 4L }
        assertEquals(AiStoryArticleStatus.SPLIT_PENDING, fourth.status)
        assertEquals(listOf(fourth.id.toString()), request.newsIds)

        send(
            AiTestFixture.EVENT_TOPIC_STORY_SPLIT_REJECTED,
            storyId,
            StorySplitRejectedEvent(
                requestId = request.requestId,
                storyId = storyId.toString(),
                newsIds = request.newsIds,
                reason = StorySplitRejectionReason.TOO_SIMILAR,
                rejectedAt = AiTestFixture.NOW
            )
        )
        awaitCondition("거절된 기사의 복귀") { storyOf(storyId)?.pendingCount == 1 }
        assertEquals(5, articlesOf(storyId).single { it.id == fourth.id }.seq)
    }

    @Test
    @DisplayName("발행 중에 멈춘 행은 회수되어 소비자의 계약대로 broker까지 간다")
    fun recoverStalePublishingRow() = runBlocking {
        val summary = AiTestFixture.storySummary(storyId = StoryId.of(UUID.randomUUID()))
        val key = summary.storyId.value.toString()
        val payload = serializer.serialize(StorySummaryCreatedEvent.from(summary, earliestCollectedAt = AiTestFixture.NOW))
        val staleClaimedAt = Instant.now().minus(Duration.ofMinutes(10))
        outboxCollection.insert(
            AiTestFixture.restoredOutbox(
                eventKey = key,
                partitionKey = key,
                payload = payload,
                status = AiOutboxStatus.PUBLISHING,
                claim = AiOutboxClaim(claimedBy = "dead-publisher", claimedAt = staleClaimedAt),
                nextRetryAt = staleClaimedAt,
                createdAt = staleClaimedAt
            )
        )

        val first = relayUseCase.relay()
        assertEquals(1, first.staleRecovered)
        // 회수가 실패 1회로 기록되어 붙는 재시도 backoff(지날 때까지 tick 반복)
        var published = first.published
        val deadline = Instant.now().plus(POLL_TIMEOUT)
        while (published == 0 && Instant.now().isBefore(deadline)) {
            delay(500)
            published += relayUseCase.relay().published
        }
        assertEquals(1, published)

        assertEquals(AiOutboxStatus.PUBLISHED.name, outboxCollection.findAll().single().status)
        val record = recordsOf(AiTestFixture.EVENT_TOPIC_SUMMARY_CREATED, key = key, expected = 1).single()
        val event = jsonMapper.readValue(record.value(), AiSummaryCreatedEvent::class.java)
        assertEquals(summary.id.value.toString(), event.summaryId)
        assertEquals(key, event.storyId)
    }

    @Test
    @DisplayName("분리 이벤트는 기사를 새 story로 옮기고 거절 이벤트는 기다리던 기사를 새 번호로 되돌린다")
    fun applySplitAndRejection() = runBlocking {
        val origin = UUID.randomUUID()
        val newStory = UUID.randomUUID()
        publishAttached(origin, count = 3, keywords = listOf("nvidia"))
        awaitCondition("기사 3건 소비") { articlesOf(origin).size == 3 }
        val (split, waiting) = articlesOf(origin).sortedBy { it.seq }
        val requestId = "split:$origin:${waiting.seq}"
        mongoTemplate.save(
            AiStoryArticleMongoDocument.fromDomain(waiting.toDomain().awaitSplit(requestId, AiTestFixture.NOW))
        ).block()

        send(
            AiTestFixture.EVENT_TOPIC_STORY_SPLIT,
            origin,
            StorySplitEvent(
                storyId = origin.toString(),
                newStoryId = newStory.toString(),
                newsIds = listOf(split.id.toString()),
                storyVersion = 9,
                storyKeywords = listOf("nvidia"),
                storyArticleCount = 2,
                newStoryVersion = 0,
                newStoryKeywords = listOf("gpu"),
                newStoryArticleCount = 1,
                splitAt = AiTestFixture.NOW
            )
        )
        send(
            AiTestFixture.EVENT_TOPIC_STORY_SPLIT_REJECTED,
            origin,
            StorySplitRejectedEvent(
                requestId = requestId,
                storyId = origin.toString(),
                newsIds = listOf(waiting.id.toString()),
                reason = StorySplitRejectionReason.TOO_SIMILAR,
                rejectedAt = AiTestFixture.NOW
            )
        )

        awaitCondition("분리와 거절 반영") {
            articlesOf(newStory).size == 1 && articlesOf(origin).none { it.status == AiStoryArticleStatus.SPLIT_PENDING }
        }
        assertEquals(split.id, articlesOf(newStory).single().id)
        assertEquals(listOf("gpu"), storyOf(newStory)?.keywords)
        assertEquals(4, articlesOf(origin).single { it.id == waiting.id }.seq)
        assertEquals(9, storyOf(origin)?.sourceVersion)
    }

    @Test
    @DisplayName("계약에 맞지 않는 메시지는 재시도 없이 DLT로 가고 DLT 수가 1 오른다")
    fun sendInvalidMessageToDlt() = runBlocking {
        val key = UUID.randomUUID().toString()
        val dltCountBefore = dltCount()

        kafkaTemplate.send(AiTestFixture.EVENT_TOPIC_STORY_ARTICLE_ATTACHED, key, """{"schemaVersion":9}""").get()

        val record = recordsOf(DLT_TOPIC, key = key, expected = 1).single()
        assertEquals("""{"schemaVersion":9}""", record.value())
        awaitCondition("DLT로 보낸 메시지 집계") { dltCount() == dltCountBefore + 1 }
        assertTrue(mongoTemplate.findAll(AiStoryMongoDocument::class.java).collectList().block()!!.isEmpty())
    }

    private fun publishAttached(
        storyId: UUID,
        count: Int,
        keywords: List<String>,
        startIndex: Int = 0
    ) {
        (startIndex until startIndex + count).forEach { index ->
            val event = StoryArticleAttachedEvent(
                storyId = storyId.toString(),
                newsId = UUID.randomUUID().toString(),
                title = "기사 $index",
                excerpt = "발췌문 $index",
                url = "https://news.example.com/$storyId/$index",
                source = StoryArticleSource.GOOGLE,
                publishedAt = Instant.now().minusSeconds(600),
                collectedAt = AiTestFixture.NOW,
                storyVersion = index.toLong(),
                storyKeywords = keywords,
                storyArticleCount = index + 1,
                attachedAt = Instant.now().minusSeconds((count - index).toLong())
            )
            kafkaTemplate.send(
                AiTestFixture.EVENT_TOPIC_STORY_ARTICLE_ATTACHED,
                storyId.toString(),
                jsonMapper.writeValueAsString(event)
            ).get()
        }
    }

    private fun send(topic: String, key: UUID, event: Any) {
        kafkaTemplate.send(topic, key.toString(), jsonMapper.writeValueAsString(event)).get()
    }

    private fun articlesOf(storyId: UUID): List<AiStoryArticleMongoDocument> {
        val query = Query(Criteria.where("storyId").`is`(storyId))

        return mongoTemplate.find(query, AiStoryArticleMongoDocument::class.java).collectList().block()!!
    }

    private fun dltCount(): Double {
        return meterRegistry.get(AiMetricContract.DLT).counter().count()
    }

    private fun gauge(name: String): Double {
        return meterRegistry.get(name).gauge().value()
    }

    private fun storyOf(storyId: UUID): AiStoryMongoDocument? {
        return mongoTemplate.findById(storyId, AiStoryMongoDocument::class.java).block()
    }

    private suspend fun awaitCondition(
        description: String,
        condition: () -> Boolean
    ) {
        val deadline = Instant.now().plus(POLL_TIMEOUT)
        while (!condition()) {
            check(Instant.now().isBefore(deadline)) { "제한 시간 안에 끝나지 않았습니다: $description" }
            delay(200)
        }
    }

    private fun recordsOf(topic: String, key: String, expected: Int): List<ConsumerRecord<String, String>> {
        val properties = mapOf(
            ConsumerConfig.BOOTSTRAP_SERVERS_CONFIG to kafkaContainer.bootstrapServers,
            ConsumerConfig.GROUP_ID_CONFIG to "ai-story-cycle-test-${UUID.randomUUID()}",
            ConsumerConfig.AUTO_OFFSET_RESET_CONFIG to "earliest",
            ConsumerConfig.KEY_DESERIALIZER_CLASS_CONFIG to StringDeserializer::class.java,
            ConsumerConfig.VALUE_DESERIALIZER_CLASS_CONFIG to StringDeserializer::class.java
        )
        KafkaConsumer<String, String>(properties).use { consumer ->
            consumer.subscribe(listOf(topic))
            val found = mutableListOf<ConsumerRecord<String, String>>()
            val deadline = Instant.now().plus(POLL_TIMEOUT)
            while (found.size < expected && Instant.now().isBefore(deadline)) {
                consumer.poll(Duration.ofMillis(500)).forEach { record ->
                    if (record.key() == key) found += record
                }
            }
            return found
        }
    }

    companion object {
        private val MODEL = LlmModel.OLLAMA_QWEN3_9B
        private val POLL_TIMEOUT: Duration = Duration.ofSeconds(20)
        private const val DLT_TOPIC = "ai.story.dlt"
        private const val AGE_TOLERANCE_SECONDS = 60.0

        private val llm = TestLlmServer()

        @JvmStatic
        @DynamicPropertySource
        fun stubUrls(registry: DynamicPropertyRegistry) {
            registry.add("kachi.ai.llm.providers.${MODEL.provider.name}.base-url") { llm.baseUrl }
        }

        @JvmStatic
        @AfterAll
        fun closeStubs() {
            llm.close()
        }
    }
}
