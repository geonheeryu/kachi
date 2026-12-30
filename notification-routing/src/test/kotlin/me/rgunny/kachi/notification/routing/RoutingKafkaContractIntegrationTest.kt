package me.rgunny.kachi.notification.routing

import java.time.Duration
import java.time.Instant
import java.util.UUID
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue
import io.micrometer.core.instrument.MeterRegistry
import me.rgunny.kachi.notification.contract.NotificationChannel
import me.rgunny.kachi.notification.contract.NotificationRequestedEvent
import me.rgunny.kachi.notification.routing.adapter.monitoring.NotificationRoutingMetricContract
import me.rgunny.kachi.notification.routing.adapter.outbound.persistence.JdbcTransactionRunner
import me.rgunny.kachi.notification.routing.adapter.outbound.persistence.jooq.tables.RoutingJobs.ROUTING_JOBS
import me.rgunny.kachi.notification.routing.application.service.RoutingEventKey
import me.rgunny.kachi.notification.routing.application.service.RoutingRequestId
import me.rgunny.kachi.notification.routing.config.NotificationRoutingProperties
import me.rgunny.kachi.notification.routing.support.RoutingTestFixture
import me.rgunny.kachi.notification.routing.support.TestStubResponse
import me.rgunny.kachi.notification.routing.support.TestStubServer
import kotlinx.coroutines.runBlocking
import org.apache.kafka.clients.consumer.ConsumerConfig
import org.apache.kafka.clients.consumer.ConsumerRecord
import org.apache.kafka.clients.consumer.KafkaConsumer
import org.apache.kafka.common.serialization.StringDeserializer
import org.jooq.DSLContext
import org.junit.jupiter.api.AfterAll
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.context.annotation.Import
import org.springframework.kafka.config.KafkaListenerEndpointRegistry
import org.springframework.kafka.core.KafkaTemplate
import org.springframework.test.context.DynamicPropertyRegistry
import org.springframework.test.context.DynamicPropertySource
import org.testcontainers.kafka.KafkaContainer
import tools.jackson.databind.json.JsonMapper

/**
 * `ai.summary.created`(schemaVersion 2), `ai.story.quarantined`, `ai.story.articles-excluded`를 소비해 `notification.requested`로 발행하는 계약의 통합 테스트.
 *
 * 입력은 producer 계약 타입(`ai-contract`)으로 만들어 발행하고, 출력은 소비자 계약 타입(`notification-contract`)으로 읽는다.
 * user-service는 테스트 JVM 안의 stub이 받는다. broker 경계에서 key·payload가 계약과 맞는지만 본다.
 */
@SpringBootTest
@Import(RoutingTestContainersConfig::class)
class RoutingKafkaContractIntegrationTest {

    @Autowired
    private lateinit var kafkaTemplate: KafkaTemplate<String, String>

    @Autowired
    private lateinit var kafkaContainer: KafkaContainer

    @Autowired
    private lateinit var properties: NotificationRoutingProperties

    @Autowired
    private lateinit var dsl: DSLContext

    @Autowired
    private lateinit var transactionRunner: JdbcTransactionRunner

    @Autowired
    private lateinit var jsonMapper: JsonMapper

    @Autowired
    private lateinit var meterRegistry: MeterRegistry

    @Autowired
    private lateinit var listenerRegistry: KafkaListenerEndpointRegistry

    @BeforeEach
    fun resetState() {
        userService.reset()
        runBlocking { transactionRunner.run { dsl.deleteFrom(ROUTING_JOBS).execute() } }
    }

    @Test
    @DisplayName("v2 요약을 소비하면 두 페이지의 구독 수신자 x 채널 전부를 sum:{storyId}:{version} requestId key로 발행한다")
    fun publishRequestedEventsForSubscribers() {
        val storyId = uniqueId("story")
        val summaryId = UUID.randomUUID().toString()
        val version = 3L
        userService.enqueue(
            RoutingTestFixture.RECIPIENTS_SEARCH_PATH,
            recipientPage(
                recipients = """[{"userId":"user-1","channel":"SLACK","keywordIndexes":[0,1]},{"userId":"user-1","channel":"TELEGRAM","keywordIndexes":[1]}]""",
                nextCursor = "\"user-1\"",
            )
        )
        userService.enqueue(
            RoutingTestFixture.RECIPIENTS_SEARCH_PATH,
            recipientPage(
                recipients = """[{"userId":"user-2","channel":"DISCORD","keywordIndexes":[0]}]""",
                nextCursor = "null",
            )
        )
        val event = RoutingTestFixture.summaryCreatedEvent(summaryId = summaryId, storyId = storyId, version = version)
        val delayCountBefore = delayCount()
        val targetsBefore = targetCount()

        kafkaTemplate.send(properties.topics.summaryCreated, storyId, jsonMapper.writeValueAsString(event)).get()

        val expectedKeywords = mapOf(
            RoutingRequestId.forSummary(storyId, version, "user-1", NotificationChannel.SLACK) to listOf("nvidia", "tsmc"),
            RoutingRequestId.forSummary(storyId, version, "user-1", NotificationChannel.TELEGRAM) to listOf("tsmc"),
            RoutingRequestId.forSummary(storyId, version, "user-2", NotificationChannel.DISCORD) to listOf("nvidia"),
        )
        val records = recordsOf(properties.requestTopic, expected = 3) { it.key() in expectedKeywords }
        assertEquals(expectedKeywords.keys, records.map { it.key() }.toSet())
        records.forEach { record ->
            val requested = jsonMapper.readValue(record.value(), NotificationRequestedEvent::class.java)
            assertEquals(NotificationRequestedEvent.CURRENT_SCHEMA_VERSION, requested.schemaVersion)
            assertEquals(record.key(), requested.requestId)
            assertEquals("notification-routing", requested.requester)
            val origin = requested.origin!!
            assertEquals(summaryId, origin.summaryId)
            assertEquals(storyId, origin.storyId)
            assertEquals(version, origin.version)
            assertEquals(expectedKeywords.getValue(record.key()), origin.keywords)
            assertEquals(requested.recipientId, origin.userId)
            assertTrue(requested.message.contains(event.title))
        }
        val requestBodies = userService.bodies.getValue(RoutingTestFixture.RECIPIENTS_SEARCH_PATH).map(jsonMapper::readTree)
        assertEquals(2, requestBodies.size)
        assertEquals(listOf("nvidia", "tsmc"), requestBodies[0].get("keywords").values().map { it.asString() })
        assertTrue(requestBodies[0].get("cursor").isNull)
        assertEquals("user-1", requestBodies[1].get("cursor").asString())
        assertEquals(delayCountBefore + 1.0, awaitAtLeast(delayCountBefore + 1.0, ::delayCount))
        assertEquals(targetsBefore + 3.0, targetCount())
    }

    @Test
    @DisplayName("story 격리를 소비하면 관리자 x 채널만큼 qrt requestId key로 발행한다")
    fun publishQuarantineRequests() {
        val storyId = uniqueId("quarantined")
        userService.respond(
            RoutingTestFixture.USERS_PATH,
            TestStubResponse(
                statusCode = 200,
                body = """{"success":true,"data":[{"userId":"user-9","channels":["SLACK","TELEGRAM"]}]}"""
            )
        )
        val event = RoutingTestFixture.storyQuarantinedEvent(quarantineId = UUID.randomUUID().toString(), storyId = storyId)
        val eventKey = RoutingEventKey.forQuarantine(event.quarantineId)

        kafkaTemplate.send(properties.topics.storyQuarantined, storyId, jsonMapper.writeValueAsString(event)).get()

        val expectedKeys = setOf(
            RoutingRequestId.forStoryProblem(eventKey, "user-9", NotificationChannel.SLACK),
            RoutingRequestId.forStoryProblem(eventKey, "user-9", NotificationChannel.TELEGRAM)
        )
        val records = recordsOf(properties.requestTopic, expected = 2) { it.key() in expectedKeys }
        assertEquals(expectedKeys, records.map { it.key() }.toSet())
        records.forEach { record ->
            val requested = jsonMapper.readValue(record.value(), NotificationRequestedEvent::class.java)
            val origin = requested.origin!!
            assertEquals(storyId, origin.storyId)
            assertEquals("user-9", origin.userId)
            assertNull(origin.summaryId)
            assertNull(origin.version)
            assertTrue(origin.keywords.isEmpty())
            assertTrue(requested.message.contains(storyId))
        }
    }

    @Test
    @DisplayName("기사 제외를 소비하면 관리자 x 채널만큼 exc requestId key로 발행한다")
    fun publishExclusionRequests() {
        val storyId = uniqueId("excluded")
        userService.respond(
            RoutingTestFixture.USERS_PATH,
            TestStubResponse(
                statusCode = 200,
                body = """{"success":true,"data":[{"userId":"user-9","channels":["SLACK","TELEGRAM"]}]}"""
            )
        )
        val event = RoutingTestFixture.storyArticlesExcludedEvent(storyId = storyId)
        val eventKey = RoutingEventKey.forExclusion(storyId, event.cutSeq)

        kafkaTemplate.send(properties.topics.storyArticlesExcluded, storyId, jsonMapper.writeValueAsString(event)).get()

        val expectedKeys = setOf(
            RoutingRequestId.forStoryProblem(eventKey, "user-9", NotificationChannel.SLACK),
            RoutingRequestId.forStoryProblem(eventKey, "user-9", NotificationChannel.TELEGRAM)
        )
        val records = recordsOf(properties.requestTopic, expected = 2) { it.key() in expectedKeys }
        assertEquals(expectedKeys, records.map { it.key() }.toSet())
        records.forEach { record ->
            val requested = jsonMapper.readValue(record.value(), NotificationRequestedEvent::class.java)
            val origin = requested.origin!!
            assertEquals(storyId, origin.storyId)
            assertEquals("user-9", origin.userId)
            assertNull(origin.summaryId)
            assertNull(origin.version)
            assertTrue(origin.keywords.isEmpty())
            assertTrue(requested.message.contains(storyId))
        }
    }

    @Test
    @DisplayName("user-service가 거듭 실패해도 DLT로 보내지 않고 회복한 뒤 발행한다")
    fun retryUntilUserServiceRecovers() {
        val storyId = uniqueId("retried")
        repeat(FAILURES_BEFORE_RECOVERY) {
            userService.enqueue(RoutingTestFixture.RECIPIENTS_SEARCH_PATH, TestStubResponse(statusCode = 503, body = "{}"))
        }
        userService.enqueue(
            RoutingTestFixture.RECIPIENTS_SEARCH_PATH,
            recipientPage(recipients = """[{"userId":"user-1","channel":"SLACK","keywordIndexes":[0]}]""", nextCursor = "null")
        )
        val event = RoutingTestFixture.summaryCreatedEvent(storyId = storyId, summaryId = UUID.randomUUID().toString())
        val dltCountBefore = dltCount()

        kafkaTemplate.send(properties.topics.summaryCreated, storyId, jsonMapper.writeValueAsString(event)).get()

        val requestId = RoutingRequestId.forSummary(storyId, event.version, "user-1", NotificationChannel.SLACK)
        assertEquals(1, recordsOf(properties.requestTopic, expected = 1) { it.key() == requestId }.size)
        assertEquals(FAILURES_BEFORE_RECOVERY + 1, userService.requestCount(RoutingTestFixture.RECIPIENTS_SEARCH_PATH))
        assertEquals(dltCountBefore, dltCount())
    }

    @Test
    @DisplayName("재시도하던 컨테이너가 멈추면 재시도 나이가 0으로 돌아가고 다시 뜨면 같은 이벤트를 발행한다")
    fun forgetRetryAgeWhenContainerStops() {
        val storyId = uniqueId("stopped")
        userService.respond(RoutingTestFixture.RECIPIENTS_SEARCH_PATH, TestStubResponse(statusCode = 503, body = "{}"))
        val event = RoutingTestFixture.summaryCreatedEvent(storyId = storyId, summaryId = UUID.randomUUID().toString())
        val container = listenerRegistry.listenerContainers.single { properties.topics.summaryCreated in it.containerProperties.topics.orEmpty() }

        kafkaTemplate.send(properties.topics.summaryCreated, storyId, jsonMapper.writeValueAsString(event)).get()
        assertTrue(awaitAtLeast(Double.MIN_VALUE, ::summaryRetryAge) > 0.0)
        container.stop()

        assertEquals(0.0, summaryRetryAge())
        userService.respond(
            RoutingTestFixture.RECIPIENTS_SEARCH_PATH,
            recipientPage(recipients = """[{"userId":"user-1","channel":"SLACK","keywordIndexes":[0]}]""", nextCursor = "null")
        )
        container.start()
        val requestId = RoutingRequestId.forSummary(storyId, event.version, "user-1", NotificationChannel.SLACK)
        assertEquals(1, recordsOf(properties.requestTopic, expected = 1) { it.key() == requestId }.size)
    }

    @Test
    @DisplayName("모르는 schemaVersion은 재시도 없이 DLT로 보내고 user-service를 부르지 않으며 접수 이벤트를 만들지 않는다")
    fun sendUnknownSchemaVersionToDlt() {
        val storyId = uniqueId("unknown-schema")
        val event = RoutingTestFixture.summaryCreatedEvent(storyId = storyId, summaryId = UUID.randomUUID().toString())
        val payload = jsonMapper.writeValueAsString(event).replace("\"schemaVersion\":2", "\"schemaVersion\":1")
        val dltCountBefore = dltCount()

        kafkaTemplate.send(properties.topics.summaryCreated, storyId, payload).get()

        val dlt = recordsOf(properties.dlt.topic, expected = 1) { it.key() == storyId }
        assertEquals(1, dlt.size)
        assertEquals(payload, dlt.single().value())
        assertTrue(awaitAtLeast(dltCountBefore + 1.0, ::dltCount) >= dltCountBefore + 1.0)
        // user-service를 부르기 전에 걸러진다.
        assertEquals(0, userService.requestCount(RoutingTestFixture.RECIPIENTS_SEARCH_PATH))
        assertTrue(recordsOf(properties.requestTopic, expected = 1, timeout = SHORT_TIMEOUT) { it.key().contains(storyId) }.isEmpty())
    }

    private fun recordsOf(
        topic: String,
        expected: Int,
        timeout: Duration = POLL_TIMEOUT,
        matches: (ConsumerRecord<String, String>) -> Boolean
    ): List<ConsumerRecord<String, String>> {
        val config = mapOf(
            ConsumerConfig.BOOTSTRAP_SERVERS_CONFIG to kafkaContainer.bootstrapServers,
            ConsumerConfig.GROUP_ID_CONFIG to "routing-contract-test-${UUID.randomUUID()}",
            ConsumerConfig.AUTO_OFFSET_RESET_CONFIG to "earliest",
            ConsumerConfig.KEY_DESERIALIZER_CLASS_CONFIG to StringDeserializer::class.java,
            ConsumerConfig.VALUE_DESERIALIZER_CLASS_CONFIG to StringDeserializer::class.java
        )
        KafkaConsumer<String, String>(config).use { consumer ->
            consumer.subscribe(listOf(topic))
            val found = mutableListOf<ConsumerRecord<String, String>>()
            val deadline = Instant.now().plus(timeout)
            while (found.size < expected && Instant.now().isBefore(deadline)) {
                consumer.poll(Duration.ofMillis(500)).forEach { record -> if (matches(record)) found += record }
            }
            return found
        }
    }

    private fun awaitAtLeast(expected: Double, read: () -> Double): Double {
        val deadline = Instant.now().plus(POLL_TIMEOUT)
        while (read() < expected && Instant.now().isBefore(deadline)) {
            Thread.sleep(METRIC_POLL_INTERVAL.toMillis())
        }
        return read()
    }

    private fun dltCount(): Double {
        return meterRegistry.get(NotificationRoutingMetricContract.Names.ROUTING_DLT).counter().count()
    }

    private fun targetCount(): Double {
        return meterRegistry.get(NotificationRoutingMetricContract.Names.ROUTING_TARGET).tags("kind", "SUMMARY").counter().count()
    }

    private fun summaryRetryAge(): Double {
        return meterRegistry.get(NotificationRoutingMetricContract.Names.ROUTING_RETRY_OLDEST_AGE).tag("kind", "SUMMARY").gauge().value()
    }

    private fun delayCount(): Double {
        return meterRegistry.find(NotificationRoutingMetricContract.Names.ROUTING_DELAY).timer()?.count()?.toDouble() ?: 0.0
    }

    private fun uniqueId(prefix: String): String = "$prefix-${UUID.randomUUID().toString().take(8)}"

    private fun recipientPage(recipients: String, nextCursor: String): TestStubResponse {
        return TestStubResponse(
            statusCode = 200,
            body = """{"success":true,"data":{"keywords":[{"canonicalKey":"nvidia","displayName":"NVIDIA"},{"canonicalKey":"tsmc","displayName":"TSMC"}],"recipients":$recipients,"nextCursor":$nextCursor},"error":null}"""
        )
    }

    companion object {
        private val POLL_TIMEOUT: Duration = Duration.ofSeconds(20)
        private val SHORT_TIMEOUT: Duration = Duration.ofSeconds(3)
        private val METRIC_POLL_INTERVAL: Duration = Duration.ofMillis(100)
        private const val FAILURES_BEFORE_RECOVERY = 5
        private val userService = TestStubServer()

        @JvmStatic
        @DynamicPropertySource
        fun stubUrls(registry: DynamicPropertyRegistry) {
            registry.add("kachi.notification.routing.user-service.base-url") { userService.baseUrl }
            registry.add("kachi.notification.routing.user-service.token") { "test-service-token" }
            registry.add("kachi.notification.routing.retry.initial-backoff") { "50ms" }
            registry.add("kachi.notification.routing.retry.max-backoff") { "100ms" }
        }

        @JvmStatic
        @AfterAll
        fun closeStub() {
            userService.close()
        }
    }
}
