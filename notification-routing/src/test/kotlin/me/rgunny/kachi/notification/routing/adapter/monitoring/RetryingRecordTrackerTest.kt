package me.rgunny.kachi.notification.routing.adapter.monitoring

import io.micrometer.prometheusmetrics.PrometheusConfig
import io.micrometer.prometheusmetrics.PrometheusMeterRegistry
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.time.ZoneId
import java.time.ZoneOffset
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import me.rgunny.kachi.notification.routing.domain.RoutingJobKind
import me.rgunny.kachi.notification.routing.support.RoutingTestFixture.NOW
import org.apache.kafka.clients.consumer.ConsumerRecord
import org.apache.kafka.clients.consumer.MockConsumer
import org.apache.kafka.common.TopicPartition
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test

@DisplayName("RetryingRecordTracker")
class RetryingRecordTrackerTest {

    private val clock = SettableClock(NOW)
    private val registry = PrometheusMeterRegistry(PrometheusConfig.DEFAULT)
    private val tracker = RetryingRecordTracker(
        kindByTopic = mapOf(SUMMARY_TOPIC to RoutingJobKind.SUMMARY, QUARANTINE_TOPIC to RoutingJobKind.QUARANTINE),
        metrics = NotificationRoutingMetrics(registry),
        clock = clock,
    )
    private val consumer = MockConsumer<String, String>("earliest")
    private val failure = IllegalStateException("user-service down")

    @Test
    @DisplayName("재시도 중인 레코드가 없으면 종류마다 0을 낸다")
    fun exposeZeroWithoutRetry() {
        assertEquals(0.0, age("SUMMARY"))
        assertEquals(0.0, age("QUARANTINE"))
        assertTrue(registry.scrape().contains("kachi_notification_routing_retry_oldest_age_seconds{kind=\"SUMMARY\"} 0.0"))
    }

    @Test
    @DisplayName("같은 레코드가 거듭 실패하면 처음 실패한 시각부터 센다")
    fun countFromFirstFailure() {
        tracker.failedDelivery(record(offset = 7), failure, 1)
        clock.advance(Duration.ofSeconds(30))
        tracker.failedDelivery(record(offset = 7), failure, 2)
        clock.advance(Duration.ofSeconds(30))

        assertEquals(60.0, age("SUMMARY"))
        assertEquals(0.0, age("QUARANTINE"))
    }

    @Test
    @DisplayName("파티션 여럿이 재시도 중이면 가장 오래된 것을 낸다")
    fun exposeOldestOfPartitions() {
        tracker.failedDelivery(record(partition = 0), failure, 1)
        clock.advance(Duration.ofSeconds(20))
        tracker.failedDelivery(record(partition = 1), failure, 1)
        clock.advance(Duration.ofSeconds(10))

        assertEquals(30.0, age("SUMMARY"))
        tracker.success(record(partition = 0), consumer)
        assertEquals(10.0, age("SUMMARY"))
    }

    @Test
    @DisplayName("처리에 성공하거나 DLT로 보내면 0으로 돌아가고 다음 레코드는 새로 센다")
    fun resetAfterSuccessOrRecovery() {
        tracker.failedDelivery(record(offset = 7), failure, 1)
        clock.advance(Duration.ofSeconds(30))
        tracker.success(record(offset = 7), consumer)
        assertEquals(0.0, age("SUMMARY"))

        tracker.failedDelivery(record(offset = 8), failure, 1)
        clock.advance(Duration.ofSeconds(5))
        assertEquals(5.0, age("SUMMARY"))
        tracker.recovered(record(offset = 8), failure)
        assertEquals(0.0, age("SUMMARY"))
    }

    @Test
    @DisplayName("같은 파티션의 다른 레코드가 실패하면 그 실패부터 센다")
    fun restartOnOtherOffset() {
        tracker.failedDelivery(record(offset = 7), failure, 1)
        clock.advance(Duration.ofSeconds(30))
        tracker.failedDelivery(record(offset = 9), failure, 1)
        clock.advance(Duration.ofSeconds(5))

        assertEquals(5.0, age("SUMMARY"))
    }

    @Test
    @DisplayName("넘기거나 잃은 파티션의 레코드는 세지 않는다")
    fun forgetRevokedPartitions() {
        tracker.failedDelivery(record(partition = 0), failure, 1)
        tracker.failedDelivery(record(partition = 1), failure, 1)
        clock.advance(Duration.ofSeconds(30))

        tracker.onPartitionsRevokedAfterCommit(consumer, listOf(TopicPartition(SUMMARY_TOPIC, 0)))
        assertEquals(30.0, age("SUMMARY"))
        tracker.onPartitionsLost(consumer, listOf(TopicPartition(SUMMARY_TOPIC, 1)))
        assertEquals(0.0, age("SUMMARY"))
    }

    private fun record(partition: Int = 0, offset: Long = 7): ConsumerRecord<String, String> {
        return ConsumerRecord(SUMMARY_TOPIC, partition, offset, "story-1", "{}")
    }

    private fun age(kind: String): Double {
        return registry.get(NotificationRoutingMetricContract.Names.ROUTING_RETRY_OLDEST_AGE).tag("kind", kind).gauge().value()
    }

    private class SettableClock(private var now: Instant) : Clock() {
        fun advance(duration: Duration) {
            now = now.plus(duration)
        }

        override fun instant(): Instant = now
        override fun getZone(): ZoneOffset = ZoneOffset.UTC
        override fun withZone(zone: ZoneId): Clock = this
    }

    private companion object {
        const val SUMMARY_TOPIC = "ai.summary.created"
        const val QUARANTINE_TOPIC = "ai.story.quarantined"
    }
}
