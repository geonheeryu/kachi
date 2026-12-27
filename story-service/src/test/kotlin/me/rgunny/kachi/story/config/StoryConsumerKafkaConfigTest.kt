package me.rgunny.kachi.story.config

import io.micrometer.core.instrument.Counter
import io.micrometer.core.instrument.MeterRegistry
import io.micrometer.core.instrument.simple.SimpleMeterRegistry
import java.time.Duration
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertSame
import me.rgunny.kachi.story.adapter.inbound.messaging.SplitRequestedKafkaListener
import me.rgunny.kachi.story.adapter.inbound.messaging.exception.InvalidNewsCollectedMessageException
import me.rgunny.kachi.story.adapter.inbound.messaging.exception.InvalidSplitRequestedMessageException
import me.rgunny.kachi.story.adapter.monitoring.StoryMetricContract
import me.rgunny.kachi.story.adapter.monitoring.StoryMetrics
import me.rgunny.kachi.story.application.exception.StoryAssemblyException
import me.rgunny.kachi.story.application.port.inbound.split.HandleSplitRequestUseCase
import me.rgunny.kachi.story.fake.RecordingHandleSplitRequestUseCase
import org.apache.kafka.clients.consumer.ConsumerRecord
import org.apache.kafka.clients.consumer.MockConsumer
import org.apache.kafka.common.TopicPartition
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import org.springframework.boot.test.context.runner.ApplicationContextRunner
import org.springframework.kafka.core.DefaultKafkaConsumerFactory
import org.springframework.kafka.core.DefaultKafkaProducerFactory
import org.springframework.kafka.core.KafkaTemplate
import org.springframework.kafka.listener.ConsumerAwareRecordRecoverer
import org.springframework.kafka.listener.ContainerProperties
import org.springframework.kafka.listener.DefaultErrorHandler
import org.springframework.util.backoff.ExponentialBackOff
import tools.jackson.databind.json.JsonMapper

/**
 * 기사 이벤트 listener와 분리 요청 listener의 error handler 조립, 분리 요청 listener의 등록 조건을 본다.
 *
 * 기사 결함과 읽을 수 없는 분리 요청은 재시도 없이 각자의 DLT, 그 밖의 실패는 상한 없는 backoff라는 분류가 여기서 정해진다.
 */
@DisplayName("StoryConsumerKafkaConfig")
class StoryConsumerKafkaConfigTest {
    private val config = StoryConsumerKafkaConfig()
    private val record = ConsumerRecord("collector.news.collected", 0, 7L, "news-1", "{}")
    private val consumer = MockConsumer<String, String>("earliest")
    private val failure = IllegalStateException("assembly failed")

    @Test
    @DisplayName("listener factory는 레코드마다 offset을 커밋한다")
    fun buildFactoryWithRecordAck() {
        val factory = config.storyConsumerKafkaListenerContainerFactory(
            consumerFactory = DefaultKafkaConsumerFactory<String, String>(emptyMap<String, Any>()),
            storyConsumerErrorHandler = DefaultErrorHandler()
        )

        assertEquals(ContainerProperties.AckMode.RECORD, factory.containerProperties.ackMode)
    }

    @Test
    @DisplayName("backoff는 initial에서 multiplier로 늘어 max-backoff에서 멈추고 전체 시간 상한이 없다")
    fun buildUnboundedExponentialBackOff() {
        val backOff = config.storyConsumerBackOff(retry())

        assertEquals(1_000, backOff.initialInterval)
        assertEquals(2.0, backOff.multiplier)
        assertEquals(30_000, backOff.maxInterval)
        assertEquals(ExponentialBackOff.DEFAULT_MAX_ELAPSED_TIME, backOff.maxElapsedTime)
        assertEquals(Long.MAX_VALUE, backOff.maxElapsedTime)
    }

    @Test
    @DisplayName("기사 결함 예외만 재시도 불가로 분류한다")
    fun classifyOnlyInvalidMessageAsNotRetryable() {
        val handler = config.storyConsumerErrorHandler(
            kafkaTemplate = KafkaTemplate(DefaultKafkaProducerFactory<String, String>(emptyMap<String, Any>())),
            properties = properties(),
            metrics = StoryMetrics(SimpleMeterRegistry())
        )

        // removeClassification 반환값: false = 재시도 불가로 등록, null = 미등록
        assertEquals(false, handler.removeClassification(InvalidNewsCollectedMessageException::class.java))
        assertNull(handler.removeClassification(StoryAssemblyException::class.java))
        assertNull(handler.removeClassification(IllegalStateException::class.java))
        assertNull(handler.removeClassification(InvalidSplitRequestedMessageException::class.java))
    }

    @Test
    @DisplayName("DLT 발행이 끝나면 받은 인자를 그대로 넘기고 한 번 센다")
    fun countAfterDltPublished() {
        var received = emptyList<Any?>()
        val delegate = ConsumerAwareRecordRecoverer { record, consumer, exception -> received = listOf(record, consumer, exception) }
        var count = 0

        config.dltCountingRecoverer(delegate) { count++ }.accept(record, consumer, failure)

        assertEquals(listOf<Any?>(record, consumer, failure), received)
        assertEquals(1, count)
    }

    @Test
    @DisplayName("DLT 발행이 실패하면 같은 예외를 전파하고 세지 않는다")
    fun doNotCountWhenDltPublishFails() {
        val publishFailure = IllegalStateException("dlt publish failed")
        val delegate = ConsumerAwareRecordRecoverer { _, _, _ -> throw publishFailure }
        var count = 0

        val thrown = assertFailsWith<IllegalStateException> {
            config.dltCountingRecoverer(delegate) { count++ }.accept(record, consumer, failure)
        }

        assertSame(publishFailure, thrown)
        assertEquals(0, count)
    }

    @Test
    @DisplayName("분리 요청 listener factory는 레코드마다 offset을 커밋한다")
    fun buildSplitRequestFactoryWithRecordAck() {
        val factory = config.splitRequestKafkaListenerContainerFactory(
            consumerFactory = DefaultKafkaConsumerFactory<String, String>(emptyMap<String, Any>()),
            splitRequestErrorHandler = DefaultErrorHandler()
        )

        assertEquals(ContainerProperties.AckMode.RECORD, factory.containerProperties.ackMode)
    }

    @Test
    @DisplayName("분리 요청 error handler는 읽을 수 없는 요청 예외만 재시도 불가로 분류한다")
    fun classifyOnlyInvalidSplitRequestAsNotRetryable() {
        val handler = config.splitRequestErrorHandler(
            kafkaTemplate = KafkaTemplate(DefaultKafkaProducerFactory<String, String>(emptyMap<String, Any>())),
            properties = properties(),
            metrics = StoryMetrics(SimpleMeterRegistry())
        )

        assertEquals(false, handler.removeClassification(InvalidSplitRequestedMessageException::class.java))
        assertNull(handler.removeClassification(InvalidNewsCollectedMessageException::class.java))
        assertNull(handler.removeClassification(IllegalArgumentException::class.java))
        assertNull(handler.removeClassification(IllegalStateException::class.java))
    }

    @Test
    @DisplayName("읽을 수 없는 분리 요청은 story.split-request.dlt의 같은 번호 파티션으로 간다")
    fun routeInvalidSplitRequestToDedicatedDlt() {
        val record = ConsumerRecord<String, String>("ai.story.split-requested", 2, 7L, "key", "{not json")

        val destination = config.splitRequestDltDestination(properties().splitRequest, record)

        assertEquals(TopicPartition("story.split-request.dlt", 2), destination)
    }

    @Test
    @DisplayName("split-request.enabled가 false이거나 없으면 분리 요청 listener 빈과 분리 요청 DLT counter가 없다")
    fun skipSplitRequestListenerWhenDisabled() {
        listenerContextRunner().withPropertyValues("kachi.story.consumer.split-request.enabled=false").run { context ->
            assertEquals(0, context.getBeansOfType(SplitRequestedKafkaListener::class.java).size)
            assertNull(splitRequestDltCounter(context.getBean(MeterRegistry::class.java)))
        }
        listenerContextRunner().run { context ->
            assertEquals(0, context.getBeansOfType(SplitRequestedKafkaListener::class.java).size)
            assertNull(splitRequestDltCounter(context.getBean(MeterRegistry::class.java)))
        }
    }

    @Test
    @DisplayName("split-request.enabled가 true면 분리 요청 listener 빈이 있고 분리 요청 DLT counter가 0이다")
    fun registerSplitRequestListenerWhenEnabled() {
        listenerContextRunner().withPropertyValues("kachi.story.consumer.split-request.enabled=true").run { context ->
            assertNull(context.startupFailure)
            assertEquals(1, context.getBeansOfType(SplitRequestedKafkaListener::class.java).size)
            assertEquals(0.0, splitRequestDltCounter(context.getBean(MeterRegistry::class.java))?.count())
        }
    }

    private fun splitRequestDltCounter(registry: MeterRegistry): Counter? {
        return registry.find(StoryMetricContract.DLT)
            .tags(StoryMetricContract.TAG_MESSAGE, StoryMetricContract.DLT_SPLIT_REQUEST)
            .counter()
    }

    private fun listenerContextRunner(): ApplicationContextRunner {
        return ApplicationContextRunner()
            .withBean(HandleSplitRequestUseCase::class.java, { RecordingHandleSplitRequestUseCase() })
            .withBean(JsonMapper::class.java, { JsonMapper.builder().build() })
            .withBean(MeterRegistry::class.java, { SimpleMeterRegistry() })
            .withBean(StoryMetrics::class.java)
            .withUserConfiguration(SplitRequestedKafkaListener::class.java)
    }

    private fun properties(): StoryConsumerProperties {
        return StoryConsumerProperties(
            groupId = "story-service",
            autoOffsetReset = "earliest",
            concurrency = 1,
            maxPollRecords = 10,
            topics = StoryConsumerProperties.Topics(newsCollected = "collector.news.collected"),
            dlt = StoryConsumerProperties.Dlt(topic = "story.assembly.dlt"),
            retry = retry(),
            splitRequest = StoryConsumerProperties.SplitRequest(
                enabled = false,
                groupId = "story-service-split-request",
                topic = "ai.story.split-requested",
                dlt = StoryConsumerProperties.Dlt(topic = "story.split-request.dlt")
            )
        )
    }

    private fun retry(): StoryConsumerProperties.Retry {
        return StoryConsumerProperties.Retry(
            initialBackoff = Duration.ofSeconds(1),
            maxBackoff = Duration.ofSeconds(30),
            multiplier = 2.0
        )
    }
}
