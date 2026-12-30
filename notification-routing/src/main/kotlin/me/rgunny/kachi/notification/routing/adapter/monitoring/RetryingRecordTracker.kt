package me.rgunny.kachi.notification.routing.adapter.monitoring

import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.util.concurrent.ConcurrentHashMap
import me.rgunny.kachi.notification.routing.domain.RoutingJobKind
import org.apache.kafka.clients.consumer.Consumer
import org.apache.kafka.clients.consumer.ConsumerRecord
import org.apache.kafka.common.TopicPartition
import org.springframework.kafka.listener.ConsumerAwareRebalanceListener
import org.springframework.kafka.listener.RecordInterceptor
import org.springframework.kafka.listener.RetryListener

/**
 * 파티션마다 재시도 중인 레코드를 추적해, 가장 오래된 것이 처음 실패한 뒤 지난 시간을 이벤트 종류마다 지표로 내는 tracker.
 *
 * 파티션을 다른 소비자에게 넘기면 그 파티션의 기록을 지우고, 넘겨받은 쪽은 자기가 처음 본 실패부터 센다.
 */
class RetryingRecordTracker(
    private val kindByTopic: Map<String, RoutingJobKind>,
    metrics: NotificationRoutingMetrics,
    private val clock: Clock,
) : RetryListener, RecordInterceptor<String, String>, ConsumerAwareRebalanceListener {

    private val retryingByPartition = ConcurrentHashMap<TopicPartition, RetryingRecord>()

    init {
        kindByTopic.values.forEach { kind -> metrics.registerRetryOldestAge(kind) { oldestAge(kind) } }
    }

    override fun failedDelivery(record: ConsumerRecord<*, *>, ex: Exception?, deliveryAttempt: Int) {
        retryingByPartition.compute(partitionOf(record)) { _, retrying ->
            if (retrying?.offset == record.offset()) retrying else RetryingRecord(record.offset(), clock.instant())
        }
    }

    override fun recovered(record: ConsumerRecord<*, *>, ex: Exception?) {
        retryingByPartition.remove(partitionOf(record))
    }

    override fun intercept(record: ConsumerRecord<String, String>, consumer: Consumer<String, String>): ConsumerRecord<String, String> {
        return record
    }

    override fun success(record: ConsumerRecord<String, String>, consumer: Consumer<String, String>) {
        retryingByPartition.remove(partitionOf(record))
    }

    override fun onPartitionsRevokedAfterCommit(consumer: Consumer<*, *>, partitions: Collection<TopicPartition>) {
        partitions.forEach(retryingByPartition::remove)
    }

    override fun onPartitionsLost(consumer: Consumer<*, *>, partitions: Collection<TopicPartition>) {
        partitions.forEach(retryingByPartition::remove)
    }

    private fun oldestAge(kind: RoutingJobKind): Duration {
        val oldestFailedAt = retryingByPartition.entries
            .filter { (partition, _) -> kindByTopic[partition.topic()] == kind }
            .minOfOrNull { (_, retrying) -> retrying.firstFailedAt }
            ?: return Duration.ZERO

        return Duration.between(oldestFailedAt, clock.instant())
    }

    private fun partitionOf(record: ConsumerRecord<*, *>): TopicPartition = TopicPartition(record.topic(), record.partition())
}
