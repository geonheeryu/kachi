package me.rgunny.kachi.notification.routing.adapter.monitoring

import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.util.concurrent.ConcurrentHashMap
import me.rgunny.kachi.notification.routing.domain.RoutingJobKind
import org.apache.kafka.clients.consumer.Consumer
import org.apache.kafka.clients.consumer.ConsumerRecord
import org.apache.kafka.common.TopicPartition
import org.springframework.context.event.EventListener
import org.springframework.kafka.event.ConsumerStoppingEvent
import org.springframework.kafka.listener.ConsumerAwareRebalanceListener
import org.springframework.kafka.listener.RecordInterceptor
import org.springframework.kafka.listener.RetryListener

/**
 * 파티션마다 재시도 중인 레코드를 추적해, 가장 오래된 것이 처음 실패한 뒤 지난 시간을 이벤트 종류마다 지표로 내는 tracker.
 *
 * 파티션을 다른 소비자에게 넘기거나 컨테이너가 멈추면 그 파티션의 기록을 지운다.
 * 리밸런스는 돌려받을 파티션도 모두 내놓게 할 수 있으므로, 내놓은 파티션의 기록은 새 배정을 보고 지운다.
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
            if (retrying?.offset == record.offset()) {
                retrying.copy(revokedFrom = null)
            } else {
                RetryingRecord(record.offset(), clock.instant())
            }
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
        partitions.forEach { partition ->
            retryingByPartition.computeIfPresent(partition) { _, retrying -> retrying.copy(revokedFrom = consumer) }
        }
    }

    override fun onPartitionsAssigned(consumer: Consumer<*, *>, partitions: Collection<TopicPartition>) {
        retryingByPartition.keys.forEach { partition ->
            retryingByPartition.computeIfPresent(partition) { _, retrying ->
                when {
                    retrying.revokedFrom !== consumer -> retrying
                    partition in partitions -> retrying.copy(revokedFrom = null)
                    else -> null
                }
            }
        }
    }

    override fun onPartitionsLost(consumer: Consumer<*, *>, partitions: Collection<TopicPartition>) {
        partitions.forEach(retryingByPartition::remove)
    }

    /** 멈추는 컨테이너가 맡은 파티션의 기록을 지우는 함수. */
    @EventListener
    fun onConsumerStopping(event: ConsumerStoppingEvent) {
        event.partitions?.forEach(retryingByPartition::remove)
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
