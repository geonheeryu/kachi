package me.rgunny.kachi.notification.routing.config

import io.micrometer.core.instrument.simple.SimpleMeterRegistry
import me.rgunny.kachi.notification.routing.adapter.monitoring.NotificationRoutingMetricContract
import me.rgunny.kachi.notification.routing.adapter.monitoring.NotificationRoutingMetrics
import me.rgunny.kachi.notification.routing.support.RoutingTestFixture
import org.apache.kafka.clients.consumer.Consumer
import org.apache.kafka.clients.consumer.ConsumerRecord
import org.apache.kafka.clients.consumer.MockConsumer
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.springframework.boot.test.system.CapturedOutput
import org.springframework.boot.test.system.OutputCaptureExtension
import org.springframework.kafka.listener.ConsumerAwareRecordRecoverer
import java.time.Duration
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertSame

@DisplayName("NotificationRoutingKafkaConfig")
class NotificationRoutingKafkaConfigTest {

    private val registry = SimpleMeterRegistry()
    private val metrics = NotificationRoutingMetrics(registry)
    private val record = ConsumerRecord("ai.summary.created", 0, 7L, "story-1", "{}")
    private val consumer = MockConsumer<String, String>("earliest")
    private val failure = IllegalStateException("routing failed")

    @Test
    @DisplayName("delegate가 정상으로 끝나면 받은 인자를 그대로 넘기고 DLT 수를 1 올린다")
    fun countAfterDelegateSucceeds() {
        var receivedRecord: ConsumerRecord<*, *>? = null
        var receivedConsumer: Consumer<*, *>? = null
        var receivedException: Exception? = null
        val delegate = ConsumerAwareRecordRecoverer { record, consumer, exception ->
            receivedRecord = record
            receivedConsumer = consumer
            receivedException = exception
        }

        NotificationRoutingKafkaConfig().dltCountingRecoverer(delegate, metrics).accept(record, consumer, failure)

        assertSame(record, receivedRecord)
        assertSame(consumer, receivedConsumer)
        assertSame(failure, receivedException)
        assertEquals(1.0, dltCount())
    }

    @Test
    @DisplayName("delegate가 던지면 같은 예외를 전파하고 DLT 수를 올리지 않는다")
    fun doNotCountWhenDelegateFails() {
        val publishFailure = IllegalStateException("dlt publish failed")
        val delegate = ConsumerAwareRecordRecoverer { _, _, _ -> throw publishFailure }

        val thrown = assertFailsWith<IllegalStateException> {
            NotificationRoutingKafkaConfig().dltCountingRecoverer(delegate, metrics).accept(record, consumer, failure)
        }

        assertSame(publishFailure, thrown)
        assertEquals(0.0, dltCount())
    }

    @Test
    @DisplayName("recoverer를 부를 때마다 DLT 수를 1씩 올린다")
    fun countEveryRecoveredRecord() {
        val recoverer = NotificationRoutingKafkaConfig().dltCountingRecoverer({ _, _, _ -> }, metrics)

        repeat(3) { recoverer.accept(record, consumer, failure) }

        assertEquals(3.0, dltCount())
    }

    @Test
    @DisplayName("2-인자 accept로 불러도 delegate를 부르고 DLT 수를 올린다")
    fun returnConsumerAwareRecoverer() {
        var delegateCalls = 0
        val delegate = ConsumerAwareRecordRecoverer { _, _, _ -> delegateCalls++ }
        val recoverer: ConsumerAwareRecordRecoverer = NotificationRoutingKafkaConfig().dltCountingRecoverer(delegate, metrics)

        recoverer.accept(record, failure)

        assertEquals(1, delegateCalls)
        assertEquals(1.0, dltCount())
    }

    @Test
    @ExtendWith(OutputCaptureExtension::class)
    @DisplayName("처리에 실패하면 레코드의 위치와 원인을 로그에 남긴다")
    fun logFailure(output: CapturedOutput) {
        NotificationRoutingKafkaConfig().failureLoggingListener().failedDelivery(record, failure, 4)

        assertContains(output.all, "topic=ai.summary.created partition=0 offset=7 attempt=4")
        assertContains(output.all, "IllegalStateException: routing failed")
    }

    @Test
    @DisplayName("재시도 간격은 1s에서 2배씩 30s까지 늘고 횟수와 시간에 상한이 없다")
    fun retryWithoutLimit() {
        val execution = NotificationRoutingKafkaConfig().unboundedBackOff(RoutingTestFixture.properties().retry).start()

        assertEquals(listOf(1_000L, 2_000L, 4_000L, 8_000L, 16_000L, 30_000L, 30_000L), List(7) { execution.nextBackOff() })
        repeat(10_000) { assertEquals(30_000L, execution.nextBackOff()) }
    }

    @Test
    @DisplayName("최대 재시도 간격과 처리 시간의 여유를 더한 값이 max.poll.interval.ms 이상이면 거부한다")
    fun rejectBackoffBeyondPollInterval() {
        val config = NotificationRoutingKafkaConfig()
        val retry = RoutingTestFixture.properties(maxBackoff = Duration.ofSeconds(30), processingAllowance = Duration.ofSeconds(10)).retry

        assertFailsWith<IllegalArgumentException> {
            config.requireBackoffWithinPollInterval(retry, mapOf("max.poll.interval.ms" to 40_000))
        }
        config.requireBackoffWithinPollInterval(retry, mapOf("max.poll.interval.ms" to "40001"))
    }

    @Test
    @DisplayName("max.poll.interval.ms를 설정하지 않으면 Kafka의 기본값 5분과 비교한다")
    fun compareWithDefaultPollInterval() {
        val config = NotificationRoutingKafkaConfig()

        val allowance = Duration.ofSeconds(100)
        assertFailsWith<IllegalArgumentException> {
            config.requireBackoffWithinPollInterval(
                RoutingTestFixture.properties(maxBackoff = Duration.ofSeconds(200), processingAllowance = allowance).retry,
                emptyMap(),
            )
        }
        config.requireBackoffWithinPollInterval(
            RoutingTestFixture.properties(maxBackoff = Duration.ofSeconds(199), processingAllowance = allowance).retry,
            emptyMap(),
        )
    }

    private fun dltCount(): Double {
        return registry.get(NotificationRoutingMetricContract.Names.ROUTING_DLT).counter().count()
    }
}
