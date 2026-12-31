package me.rgunny.kachi.notification.routing.adapter.monitoring

import io.micrometer.prometheusmetrics.PrometheusConfig
import io.micrometer.prometheusmetrics.PrometheusMeterRegistry
import java.time.Duration
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import me.rgunny.kachi.notification.routing.domain.RoutingJobKind
import me.rgunny.kachi.notification.routing.support.MutableClock
import org.apache.kafka.clients.consumer.ConsumerRecord
import org.apache.kafka.clients.consumer.MockConsumer
import org.apache.kafka.common.TopicPartition
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import org.springframework.kafka.event.ConsumerStoppingEvent

@DisplayName("RetryingRecordTracker")
class RetryingRecordTrackerTest {

    private val clock = MutableClock()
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
    @DisplayName("모두 내놓았다가 돌려받은 파티션의 레코드는 처음 실패한 시각부터 이어서 센다")
    fun keepAgeAcrossReassignment() {
        tracker.failedDelivery(record(partition = 0), failure, 1)
        clock.advance(Duration.ofSeconds(30))

        tracker.onPartitionsRevokedAfterCommit(consumer, listOf(partition(0), partition(1)))
        assertEquals(30.0, age("SUMMARY"))
        tracker.onPartitionsAssigned(consumer, listOf(partition(0)))
        clock.advance(Duration.ofSeconds(30))
        tracker.failedDelivery(record(partition = 0), failure, 1)

        assertEquals(60.0, age("SUMMARY"))
    }

    @Test
    @DisplayName("내놓고 돌려받지 못한 파티션과 잃은 파티션의 레코드는 세지 않는다")
    fun forgetPartitionsNotReturned() {
        tracker.failedDelivery(record(partition = 0), failure, 1)
        clock.advance(Duration.ofSeconds(10))
        tracker.failedDelivery(record(partition = 1), failure, 1)
        clock.advance(Duration.ofSeconds(20))

        tracker.onPartitionsRevokedAfterCommit(consumer, listOf(partition(0), partition(1)))
        tracker.onPartitionsAssigned(consumer, listOf(partition(1)))
        assertEquals(20.0, age("SUMMARY"))
        tracker.onPartitionsLost(consumer, listOf(partition(1)))
        assertEquals(0.0, age("SUMMARY"))
    }

    @Test
    @DisplayName("다른 소비자의 배정은 이 소비자가 내놓은 파티션의 기록을 지우지 않는다")
    fun ignoreAssignmentOfOtherConsumer() {
        tracker.failedDelivery(record(partition = 0), failure, 1)
        clock.advance(Duration.ofSeconds(30))

        tracker.onPartitionsRevokedAfterCommit(consumer, listOf(partition(0)))
        tracker.onPartitionsAssigned(MockConsumer<String, String>("earliest"), emptyList())
        assertEquals(30.0, age("SUMMARY"))
        tracker.onPartitionsAssigned(consumer, emptyList())
        assertEquals(0.0, age("SUMMARY"))
    }

    @Test
    @DisplayName("같은 프로세스의 다른 소비자가 넘겨받아 실패한 레코드는 앞 소비자의 배정이 끝나도 센다")
    fun keepRecordTakenOverInProcess() {
        tracker.failedDelivery(record(partition = 0), failure, 1)
        tracker.onPartitionsRevokedAfterCommit(consumer, listOf(partition(0)))
        tracker.failedDelivery(record(partition = 0), failure, 1)
        clock.advance(Duration.ofSeconds(30))

        tracker.onPartitionsAssigned(consumer, emptyList())

        assertEquals(30.0, age("SUMMARY"))
    }

    @Test
    @DisplayName("멈추는 컨테이너가 맡은 파티션의 레코드는 세지 않는다")
    fun forgetPartitionsOfStoppingContainer() {
        tracker.failedDelivery(record(partition = 0), failure, 1)
        clock.advance(Duration.ofSeconds(30))

        tracker.onConsumerStopping(ConsumerStoppingEvent(this, this, consumer, listOf(partition(0))))

        assertEquals(0.0, age("SUMMARY"))
    }

    private fun record(partition: Int = 0, offset: Long = 7): ConsumerRecord<String, String> {
        return ConsumerRecord(SUMMARY_TOPIC, partition, offset, "story-1", "{}")
    }

    private fun partition(number: Int): TopicPartition = TopicPartition(SUMMARY_TOPIC, number)

    private fun age(kind: String): Double {
        return registry.get(NotificationRoutingMetricContract.Names.ROUTING_RETRY_OLDEST_AGE).tag("kind", kind).gauge().value()
    }

    private companion object {
        const val SUMMARY_TOPIC = "ai.summary.created"
        const val QUARANTINE_TOPIC = "ai.story.quarantined"
    }
}
