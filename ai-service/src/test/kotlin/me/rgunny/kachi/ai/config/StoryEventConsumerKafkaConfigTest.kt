package me.rgunny.kachi.ai.config

import io.micrometer.core.instrument.simple.SimpleMeterRegistry
import java.time.Duration
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertSame
import me.rgunny.kachi.ai.adapter.inbound.messaging.exception.InvalidStoryEventMessageException
import me.rgunny.kachi.ai.adapter.monitoring.AiMetricContract
import me.rgunny.kachi.ai.adapter.monitoring.DltMetrics
import me.rgunny.kachi.ai.adapter.monitoring.StoryConsumerMetrics
import me.rgunny.kachi.ai.application.exception.StoryArticleNotRecordedException
import me.rgunny.kachi.ai.application.exception.StoryMergeCycleException
import me.rgunny.kachi.ai.application.exception.StoryRecordConflictException
import me.rgunny.kachi.ai.fixture.AiTestFixture
import org.apache.kafka.clients.consumer.ConsumerRecord
import org.apache.kafka.clients.consumer.MockConsumer
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import org.springframework.kafka.core.DefaultKafkaConsumerFactory
import org.springframework.kafka.core.DefaultKafkaProducerFactory
import org.springframework.kafka.core.KafkaTemplate
import org.springframework.kafka.listener.ConsumerAwareRecordRecoverer
import org.springframework.kafka.listener.ContainerProperties
import org.springframework.kafka.listener.DefaultErrorHandler
import org.springframework.util.backoff.ExponentialBackOff

/**
 * story 이벤트 listener의 error handler 조립을 보는 테스트.
 *
 * 메시지 결함은 재시도 없이 DLT, 그 밖의 실패는 상한 없는 backoff라는 분류가 여기서 정해진다.
 */
@DisplayName("StoryEventConsumerKafkaConfig")
class StoryEventConsumerKafkaConfigTest {
    private val config = StoryEventConsumerKafkaConfig()
    private val registry = SimpleMeterRegistry()
    private val metrics = DltMetrics(registry)
    private val tracker = config.retryingRecordTracker(properties(), StoryConsumerMetrics(registry), AiTestFixture.CLOCK)
    private val record = ConsumerRecord("story.article.attached", 0, 7L, "story-1", "{}")
    private val consumer = MockConsumer<String, String>("earliest")
    private val failure = IllegalStateException("record failed")

    @Test
    @DisplayName("listener factory는 레코드마다 offset을 커밋한다")
    fun buildFactoryWithRecordAck() {
        val factory = config.storyEventKafkaListenerContainerFactory(
            consumerFactory = DefaultKafkaConsumerFactory<String, String>(emptyMap<String, Any>()),
            storyEventConsumerErrorHandler = DefaultErrorHandler(),
            retryingRecordTracker = tracker
        )

        assertEquals(ContainerProperties.AckMode.RECORD, factory.containerProperties.ackMode)
    }

    @Test
    @DisplayName("backoff는 initial에서 multiplier로 늘어 max-backoff에서 멈추고 전체 시간 상한이 없다")
    fun buildUnboundedExponentialBackOff() {
        val backOff = config.storyEventConsumerBackOff(retry())

        assertEquals(1_000, backOff.initialInterval)
        assertEquals(2.0, backOff.multiplier)
        assertEquals(30_000, backOff.maxInterval)
        assertEquals(ExponentialBackOff.DEFAULT_MAX_ELAPSED_TIME, backOff.maxElapsedTime)
        assertEquals(Long.MAX_VALUE, backOff.maxElapsedTime)
    }

    @Test
    @DisplayName("메시지 결함과 흡수 체인의 순환만 재시도 불가로 분류한다")
    fun classifyPermanentFailuresAsNotRetryable() {
        val handler = config.storyEventConsumerErrorHandler(
            kafkaTemplate = KafkaTemplate(DefaultKafkaProducerFactory<String, String>(emptyMap<String, Any>())),
            properties = properties(),
            metrics = metrics,
            retryingRecordTracker = tracker
        )

        // removeClassification 반환값: false = 재시도 불가로 등록, null = 미등록
        assertEquals(false, handler.removeClassification(InvalidStoryEventMessageException::class.java))
        assertEquals(false, handler.removeClassification(StoryMergeCycleException::class.java))
        assertNull(handler.removeClassification(StoryArticleNotRecordedException::class.java))
        assertNull(handler.removeClassification(StoryRecordConflictException::class.java))
        assertNull(handler.removeClassification(IllegalStateException::class.java))
    }

    @Test
    @DisplayName("DLT 발행이 끝나면 받은 인자를 그대로 넘기고 한 번 센다")
    fun countAfterDltPublished() {
        var received = emptyList<Any?>()
        val delegate = ConsumerAwareRecordRecoverer { record, consumer, exception -> received = listOf(record, consumer, exception) }

        config.dltCountingRecoverer(delegate, metrics).accept(record, consumer, failure)

        assertEquals(listOf<Any?>(record, consumer, failure), received)
        assertEquals(1.0, dltCount())
    }

    @Test
    @DisplayName("DLT 발행이 실패하면 같은 예외를 전파하고 세지 않는다")
    fun doNotCountWhenDltPublishFails() {
        val publishFailure = IllegalStateException("dlt publish failed")
        val delegate = ConsumerAwareRecordRecoverer { _, _, _ -> throw publishFailure }

        val thrown = assertFailsWith<IllegalStateException> {
            config.dltCountingRecoverer(delegate, metrics).accept(record, consumer, failure)
        }

        assertSame(publishFailure, thrown)
        assertEquals(0.0, dltCount())
    }

    private fun dltCount(): Double {
        return registry.get(AiMetricContract.DLT).counter().count()
    }

    private fun properties(): StoryEventConsumerProperties {
        return StoryEventConsumerProperties(
            groupId = "ai-service",
            autoOffsetReset = "earliest",
            concurrency = 1,
            maxPollRecords = 10,
            topics = AiTestFixture.consumerTopics(),
            dlt = StoryEventConsumerProperties.Dlt(topic = "ai.story.dlt"),
            retry = retry()
        )
    }

    private fun retry(): StoryEventConsumerProperties.Retry {
        return StoryEventConsumerProperties.Retry(
            initialBackoff = Duration.ofSeconds(1),
            maxBackoff = Duration.ofSeconds(30),
            multiplier = 2.0
        )
    }
}
