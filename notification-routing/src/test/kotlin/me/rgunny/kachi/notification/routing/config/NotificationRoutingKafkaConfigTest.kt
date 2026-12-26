package me.rgunny.kachi.notification.routing.config

import io.micrometer.core.instrument.simple.SimpleMeterRegistry
import me.rgunny.kachi.notification.routing.adapter.monitoring.NotificationRoutingMetricContract
import me.rgunny.kachi.notification.routing.adapter.monitoring.NotificationRoutingMetrics
import org.apache.kafka.clients.consumer.Consumer
import org.apache.kafka.clients.consumer.ConsumerRecord
import org.apache.kafka.clients.consumer.MockConsumer
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import org.springframework.kafka.listener.ConsumerAwareRecordRecoverer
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

    private fun dltCount(): Double {
        return registry.get(NotificationRoutingMetricContract.Names.ROUTING_DLT).counter().count()
    }
}
