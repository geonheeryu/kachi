package me.rgunny.kachi.story

import io.micrometer.core.instrument.MeterRegistry
import java.time.Duration
import java.time.Instant
import java.util.UUID
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlinx.coroutines.runBlocking
import me.rgunny.kachi.ai.contract.AiStorySplitRequestedEvent
import me.rgunny.kachi.story.adapter.monitoring.StoryMetricContract
import me.rgunny.kachi.story.adapter.outbound.persistence.story.StoryArticleMongoDocument
import me.rgunny.kachi.story.adapter.outbound.persistence.story.StoryMongoDocument
import me.rgunny.kachi.story.adapter.outbound.persistence.story.StorySplitRequestMongoDocument
import me.rgunny.kachi.story.application.port.inbound.merge.MergeOpenStoriesUseCase
import me.rgunny.kachi.story.application.port.inbound.outbox.RelayStoryOutboxUseCase
import me.rgunny.kachi.story.application.port.outbound.candidateindex.CandidateIndexPort
import me.rgunny.kachi.story.application.port.outbound.candidateindex.model.IndexedArticle
import me.rgunny.kachi.story.config.StoryConsumerProperties
import me.rgunny.kachi.story.config.StoryEventsProperties
import me.rgunny.kachi.story.contract.StorySplitEvent
import me.rgunny.kachi.story.contract.StorySplitRejectedEvent
import me.rgunny.kachi.story.contract.StorySplitRejectionReason
import me.rgunny.kachi.story.domain.Embedding
import me.rgunny.kachi.story.domain.NewsId
import me.rgunny.kachi.story.domain.Story
import me.rgunny.kachi.story.domain.StoryArticle
import me.rgunny.kachi.story.domain.StoryId
import me.rgunny.kachi.story.domain.StoryStatus
import me.rgunny.kachi.story.domain.outbox.StoryOutboxEventType
import me.rgunny.kachi.story.fixture.StoryTestFixture
import me.rgunny.kachi.story.support.StoryOutboxCollection
import org.apache.kafka.clients.consumer.ConsumerConfig
import org.apache.kafka.clients.consumer.ConsumerRecord
import org.apache.kafka.clients.consumer.KafkaConsumer
import org.apache.kafka.common.serialization.StringDeserializer
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.context.annotation.Import
import org.springframework.data.mongodb.core.ReactiveMongoTemplate
import org.springframework.data.mongodb.core.query.Query
import org.springframework.data.mongodb.core.query.Update
import org.springframework.kafka.core.KafkaTemplate
import org.springframework.test.context.ActiveProfiles
import org.testcontainers.kafka.KafkaContainer
import tools.jackson.databind.json.JsonMapper

/**
 * 분리 요청 레코드에서 응답 레코드까지를 Kafka와 MongoDB로 잇는 통합 테스트.
 *
 * story와 기사는 저장소에 직접 심고, 요청은 producer 계약 타입(`ai-contract`)으로 만들어 `ai.story.split-requested`에 발행한다.
 * 응답은 소비자와 relay가 만든 레코드를 소비자 계약 타입(`story-contract`)으로 읽는다.
 */
@ActiveProfiles("test")
// scheduler tick이 테스트 사이에 끼어들지 않도록 첫 실행을 멀리 미루고, relay는 테스트가 직접 부른다.
@SpringBootTest(
    properties = [
        "kachi.story.consumer.split-request.enabled=true",
        "kachi.story.outbox.relay.enabled=true",
        "kachi.story.outbox.relay.initial-delay=1h",
        "kachi.story.events.enabled=true"
    ]
)
@Import(StoryServiceTestContainersConfig::class)
class StorySplitRequestKafkaIntegrationTest {

    @Autowired
    private lateinit var kafkaTemplate: KafkaTemplate<String, String>

    @Autowired
    private lateinit var kafkaContainer: KafkaContainer

    @Autowired
    private lateinit var consumerProperties: StoryConsumerProperties

    @Autowired
    private lateinit var eventsProperties: StoryEventsProperties

    @Autowired
    private lateinit var relayUseCase: RelayStoryOutboxUseCase

    @Autowired
    private lateinit var mergeOpenStoriesUseCase: MergeOpenStoriesUseCase

    @Autowired
    private lateinit var candidateIndexPort: CandidateIndexPort

    @Autowired
    private lateinit var mongoTemplate: ReactiveMongoTemplate

    @Autowired
    private lateinit var jsonMapper: JsonMapper

    @Autowired
    private lateinit var meterRegistry: MeterRegistry

    private val outboxCollection by lazy { StoryOutboxCollection(mongoTemplate) }

    @BeforeEach
    fun resetState() {
        mongoTemplate.remove(StoryMongoDocument::class.java).all().block()
        mongoTemplate.remove(StoryArticleMongoDocument::class.java).all().block()
        mongoTemplate.remove(StorySplitRequestMongoDocument::class.java).all().block()
        outboxCollection.clear()
        runBlocking { candidateIndexPort.deleteCollectedBefore(FAR_FUTURE) }
    }

    @Test
    @DisplayName("임베딩이 먼 묶음의 분리를 요청하면 story.split 레코드가 오고 두 story가 서로를 병합 금지 상대로 갖는다")
    fun splitDistantCluster() {
        val storyId = StoryId.newId()
        val staying = listOf(article(storyId, NVIDIA_VECTOR, "nvidia"), article(storyId, NVIDIA_VECTOR, "nvidia"))
        val leaving = listOf(article(storyId, TESLA_VECTOR, "tesla"), article(storyId, TESLA_VECTOR, "tesla"))
        seedStory(staying + leaving)
        val request = request(storyId, leaving.map { it.newsId })

        publish(request)

        val record = splitRecordsOf(storyId).single()
        assertEquals(storyId.value.toString(), record.key())
        val payload = jsonMapper.readValue(record.value(), StorySplitEvent::class.java)
        assertEquals(StorySplitEvent.CURRENT_SCHEMA_VERSION, payload.schemaVersion)
        assertEquals(storyId.value.toString(), payload.storyId)
        assertEquals(request.newsIds.toSet(), payload.newsIds.toSet())
        assertEquals(request.newsIds.size, payload.newsIds.size)

        val original = storedStory(storyId.value)
        val newStory = storedStory(UUID.fromString(payload.newStoryId))
        assertEquals(original.version, payload.storyVersion)
        assertEquals(original.keywords, payload.storyKeywords)
        assertEquals(original.articleCount, payload.storyArticleCount)
        assertEquals(newStory.version, payload.newStoryVersion)
        assertEquals(newStory.keywords, payload.newStoryKeywords)
        assertEquals(newStory.articleCount, payload.newStoryArticleCount)
        assertEquals(listOf("nvidia"), original.keywords)
        assertEquals(2, original.articleCount)
        assertEquals(listOf("tesla"), newStory.keywords)
        assertEquals(2, newStory.articleCount)

        assertEquals(listOf(newStory.id), original.noMergeWith)
        assertEquals(listOf(original.id), newStory.noMergeWith)
        assertEquals(original.id, newStory.parentStoryId)
        assertEquals(leaving.map { it.newsId.value }.toSet(), storedNewsIdsOf(newStory.id))
        assertEquals(staying.map { it.newsId.value }.toSet(), storedNewsIdsOf(original.id))
    }

    @Test
    @DisplayName("임베딩이 가까운 기사의 분리를 요청하면 TOO_SIMILAR 거절 레코드가 오고 story가 그대로다")
    fun rejectSimilarArticles() {
        val storyId = StoryId.newId()
        val articles = listOf(
            article(storyId, NVIDIA_VECTOR, "nvidia"),
            article(storyId, NVIDIA_VECTOR, "nvidia"),
            article(storyId, NEAR_NVIDIA_VECTOR, "nvidia")
        )
        val seeded = seedStory(articles)
        val request = request(storyId, listOf(articles.last().newsId))

        publish(request)

        val record = rejectedRecordsOf(request.requestId).single()
        assertEquals(storyId.value.toString(), record.key())
        val payload = jsonMapper.readValue(record.value(), StorySplitRejectedEvent::class.java)
        assertEquals(StorySplitRejectedEvent.CURRENT_SCHEMA_VERSION, payload.schemaVersion)
        assertEquals(storyId.value.toString(), payload.storyId)
        assertEquals(StorySplitRejectionReason.TOO_SIMILAR, payload.reason)
        assertEquals(request.newsIds, payload.newsIds)

        val stored = mongoTemplate.findAll(StoryMongoDocument::class.java).collectList().block()!!.single()
        assertEquals(seeded.version, stored.version)
        assertEquals(3, stored.articleCount)
        assertEquals(emptyList(), stored.noMergeWith)
        assertEquals(articles.map { it.newsId.value }.toSet(), storedNewsIdsOf(storyId.value))
        assertEquals(0, outboxCollection.findAll().count { it.eventType == StoryOutboxEventType.SPLIT.name })
    }

    @Test
    @DisplayName("story에 없는 newsId는 NOT_IN_STORY로 답하고 나머지는 나눠, 두 레코드의 newsIds를 합치면 요청과 같다")
    fun answerMissingArticleAndSplitTheRest() {
        val storyId = StoryId.newId()
        val staying = listOf(article(storyId, NVIDIA_VECTOR, "nvidia"), article(storyId, NVIDIA_VECTOR, "nvidia"))
        val leaving = article(storyId, TESLA_VECTOR, "tesla")
        seedStory(staying + leaving)
        val missing = NewsId.of(UUID.randomUUID())
        val request = request(storyId, listOf(leaving.newsId, missing))

        publish(request)

        val split = jsonMapper.readValue(splitRecordsOf(storyId).single().value(), StorySplitEvent::class.java)
        val rejected = jsonMapper.readValue(
            rejectedRecordsOf(request.requestId).single().value(),
            StorySplitRejectedEvent::class.java
        )
        assertEquals(listOf(leaving.newsId.value.toString()), split.newsIds)
        assertEquals(StorySplitRejectionReason.NOT_IN_STORY, rejected.reason)
        assertEquals(listOf(missing.value.toString()), rejected.newsIds)
        assertEquals(request.newsIds.sorted(), (split.newsIds + rejected.newsIds).sorted())
        assertEquals(setOf(leaving.newsId.value), storedNewsIdsOf(UUID.fromString(split.newStoryId)))
    }

    @Test
    @DisplayName("같은 요청 레코드를 두 번 발행해도 story.split 레코드와 새 story는 하나다")
    fun replaySameRequest() {
        val storyId = StoryId.newId()
        val leaving = article(storyId, TESLA_VECTOR, "tesla")
        seedStory(listOf(article(storyId, NVIDIA_VECTOR, "nvidia"), article(storyId, NVIDIA_VECTOR, "nvidia"), leaving))
        val request = request(storyId, listOf(leaving.newsId))
        // 같은 키라 같은 파티션에서 두 요청 뒤에 처리되는 요청(응답이 오면 앞의 두 레코드는 처리가 끝난 상태)
        val following = request(storyId, listOf(NewsId.of(UUID.randomUUID())))
        val replayedBefore = replayedCount()

        publish(request)
        publish(request)
        publish(following)
        rejectedRecordsOf(following.requestId)

        assertEquals(1, splitRecordsOf(storyId).size)
        assertEquals(1, outboxCollection.findAll().count { it.eventType == StoryOutboxEventType.SPLIT.name })
        assertEquals(2, mongoTemplate.count(Query(), StoryMongoDocument::class.java).block())
        assertEquals(
            setOf(request.requestId, following.requestId),
            mongoTemplate.findAll(StorySplitRequestMongoDocument::class.java).collectList().block()!!.map { it.id }.toSet()
        )
        assertEquals(replayedBefore + 1.0, replayedCount())
    }

    @Test
    @DisplayName("JSON이 아닌 payload는 분리 요청 DLT로 가서 세고 뒤이은 정상 요청이 처리된다")
    fun sendUnreadablePayloadToDlt() {
        val storyId = StoryId.newId()
        val leaving = article(storyId, TESLA_VECTOR, "tesla")
        seedStory(listOf(article(storyId, NVIDIA_VECTOR, "nvidia"), leaving))
        val unreadable = "not-json-${UUID.randomUUID()}"
        val request = request(storyId, listOf(leaving.newsId))
        val dltCountBefore = splitRequestDltCount()

        kafkaTemplate.send(consumerProperties.splitRequest.topic, storyId.value.toString(), unreadable).get()
        publish(request)

        val dlt = recordsOf(consumerProperties.splitRequest.dlt.topic, expected = 1) { it.value() == unreadable }
        assertEquals(storyId.value.toString(), dlt.single().key())
        val split = jsonMapper.readValue(splitRecordsOf(storyId).single().value(), StorySplitEvent::class.java)
        assertEquals(request.newsIds, split.newsIds)
        assertEquals(2, mongoTemplate.count(Query(), StoryMongoDocument::class.java).block())
        assertEquals(dltCountBefore + 1.0, splitRequestDltCount())
    }

    @Test
    @DisplayName("주기 병합은 나눈 두 story를 기사 쌍 평균 코사인이 thetaHigh 이상이어도 다시 합치지 않는다")
    fun keepSplitStoriesApartOnMerge() {
        val storyId = StoryId.newId()
        val leaving = article(storyId, TESLA_VECTOR, "tesla")
        seedStory(listOf(article(storyId, NVIDIA_VECTOR, "nvidia"), article(storyId, NVIDIA_VECTOR, "nvidia"), leaving))
        publish(request(storyId, listOf(leaving.newsId)))
        val split = jsonMapper.readValue(splitRecordsOf(storyId).single().value(), StorySplitEvent::class.java)
        val newStoryId = UUID.fromString(split.newStoryId)

        val merged = runBlocking { mergeOpenStoriesUseCase.mergeOpenStories() }

        assertEquals(2, merged.scannedCount)
        assertEquals(0, merged.mergedCount)

        // 두 story의 centroid를 같은 단위 벡터(기사 쌍 평균 코사인 1)로 덮어쓴다.
        overwriteStories(Update().set(StoryMongoDocument.FIELD_CENTROID, centroidValuesOf(NVIDIA_VECTOR)))

        val mergedWithNearCentroids = runBlocking { mergeOpenStoriesUseCase.mergeOpenStories() }

        assertEquals(2, mergedWithNearCentroids.scannedCount)
        assertEquals(0, mergedWithNearCentroids.mergedCount)
        assertEquals(StoryStatus.OPEN.name, storedStory(storyId.value).status)
        assertEquals(StoryStatus.OPEN.name, storedStory(newStoryId).status)
        assertEquals(setOf(leaving.newsId.value), storedNewsIdsOf(newStoryId))

        // 병합 금지 상대를 지우면 같은 centroid의 쌍이 합쳐진다(덮어쓴 centroid가 병합 조건을 채운다는 대조).
        overwriteStories(Update().set(StoryMongoDocument.FIELD_NO_MERGE_WITH, emptyList<UUID>()))

        val mergedWithoutBlock = runBlocking { mergeOpenStoriesUseCase.mergeOpenStories() }

        assertEquals(1, mergedWithoutBlock.mergedCount)
    }

    private fun splitRequestDltCount(): Double {
        return meterRegistry.get(StoryMetricContract.DLT)
            .tags(StoryMetricContract.TAG_MESSAGE, StoryMetricContract.DLT_SPLIT_REQUEST)
            .counter()
            .count()
    }

    private fun publish(request: AiStorySplitRequestedEvent) {
        kafkaTemplate.send(consumerProperties.splitRequest.topic, request.storyId, jsonMapper.writeValueAsString(request)).get()
    }

    private fun splitRecordsOf(storyId: StoryId): List<ConsumerRecord<String, String>> {
        return recordsOf(eventsProperties.topics.split, expected = 1) { it.key() == storyId.value.toString() }
    }

    private fun rejectedRecordsOf(requestId: String): List<ConsumerRecord<String, String>> {
        return recordsOf(eventsProperties.topics.splitRejected, expected = 1) {
            jsonMapper.readValue(it.value(), StorySplitRejectedEvent::class.java).requestId == requestId
        }
    }

    /**
     * [topic]을 처음부터 읽어 [matches]에 맞는 레코드를 [expected]건 이상 모은다.
     *
     * poll마다 그 앞에 relay를 한 번 실행한다.
     */
    private fun recordsOf(
        topic: String,
        expected: Int,
        matches: (ConsumerRecord<String, String>) -> Boolean
    ): List<ConsumerRecord<String, String>> {
        val config = mapOf(
            ConsumerConfig.BOOTSTRAP_SERVERS_CONFIG to kafkaContainer.bootstrapServers,
            ConsumerConfig.GROUP_ID_CONFIG to "story-split-request-test-${UUID.randomUUID()}",
            ConsumerConfig.AUTO_OFFSET_RESET_CONFIG to "earliest",
            ConsumerConfig.KEY_DESERIALIZER_CLASS_CONFIG to StringDeserializer::class.java,
            ConsumerConfig.VALUE_DESERIALIZER_CLASS_CONFIG to StringDeserializer::class.java
        )
        KafkaConsumer<String, String>(config).use { consumer ->
            consumer.subscribe(listOf(topic))
            val found = mutableListOf<ConsumerRecord<String, String>>()
            val deadline = Instant.now().plus(POLL_TIMEOUT)
            while (found.size < expected && Instant.now().isBefore(deadline)) {
                runBlocking { relayUseCase.relay() }
                consumer.poll(Duration.ofMillis(500)).forEach { record -> if (matches(record)) found += record }
            }
            assertTrue(found.size >= expected, "topic $topic 에서 레코드 $expected 건을 기다렸으나 ${found.size} 건이다")

            return found
        }
    }

    /**
     * [articles]로 이뤄진 OPEN story 하나를 Mongo와 색인에 심는다.
     */
    private fun seedStory(articles: List<StoryArticle>): Story {
        val openedAt = Instant.now()
        val story = articles.drop(1).fold(Story.open(articles.first(), openedAt)) { story, article ->
            story.attach(article, openedAt)
        }
        mongoTemplate.insert(StoryMongoDocument.fromDomain(story)).block()
        articles.forEach { mongoTemplate.insert(StoryArticleMongoDocument.fromDomain(it)).block() }
        runBlocking { candidateIndexPort.upsert(articles.map(IndexedArticle::from)) }

        return story
    }

    private fun article(storyId: StoryId, embedding: Embedding, keyword: String): StoryArticle {
        val now = Instant.now()

        return StoryTestFixture.article(
            newsId = NewsId.of(UUID.randomUUID()),
            url = "https://kachi.com/news/${UUID.randomUUID()}",
            publishedAt = now.minus(Duration.ofHours(1)),
            collectedAt = now,
            keywords = listOf(keyword),
            embedding = embedding,
            storyId = storyId,
            attachedAt = now
        )
    }

    private fun request(storyId: StoryId, newsIds: List<NewsId>): AiStorySplitRequestedEvent {
        return AiStorySplitRequestedEvent(
            requestId = UUID.randomUUID().toString(),
            storyId = storyId.value.toString(),
            newsIds = newsIds.map { it.value.toString() },
            requestedAt = Instant.now()
        )
    }

    private fun storedStory(id: UUID): StoryMongoDocument {
        return mongoTemplate.findById(id, StoryMongoDocument::class.java).block()!!
    }

    private fun storedNewsIdsOf(storyId: UUID): Set<UUID> {
        return mongoTemplate.findAll(StoryArticleMongoDocument::class.java).collectList().block()!!
            .filter { it.storyId == storyId }
            .map { it.id }
            .toSet()
    }

    private fun overwriteStories(update: Update) {
        mongoTemplate.updateMulti(Query(), update, StoryMongoDocument::class.java).block()
    }

    private fun centroidValuesOf(embedding: Embedding): DoubleArray {
        val values = embedding.values

        return DoubleArray(values.size) { values[it].toDouble() }
    }

    private fun replayedCount(): Double {
        return meterRegistry.counter(SPLIT_METRIC_NAME, "outcome", "replayed", "reason", "none").count()
    }

    private companion object {
        val POLL_TIMEOUT: Duration = Duration.ofSeconds(30)
        val FAR_FUTURE: Instant = Instant.parse("2100-01-01T00:00:00Z")

        const val SPLIT_METRIC_NAME = "kachi.story.split.auto"

        val NVIDIA_VECTOR: Embedding = StoryTestFixture.embedding(1f, 0f)

        /** [NVIDIA_VECTOR]와 코사인이 0.99인 벡터. */
        val NEAR_NVIDIA_VECTOR: Embedding = StoryTestFixture.unitEmbedding(0.9f, 0.1f)

        /** [NVIDIA_VECTOR]와 직교하는 벡터. */
        val TESLA_VECTOR: Embedding = StoryTestFixture.embedding(0f, 1f)
    }
}
