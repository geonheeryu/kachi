package me.rgunny.kachi.collector.adapter.outbound.outbox

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.future.await
import me.rgunny.kachi.collector.application.exception.CollectorOutboxErrorCode
import me.rgunny.kachi.collector.application.exception.CollectorOutboxPublishException
import me.rgunny.kachi.collector.application.port.outbound.outbox.CollectorOutboxPublisherPort
import me.rgunny.kachi.collector.domain.outbox.CollectorOutbox
import me.rgunny.kachi.collector.domain.outbox.CollectorOutboxEventType
import org.springframework.kafka.core.KafkaTemplate

/**
 * outbox 행 하나를 Kafka 레코드 하나로 발행하는 어댑터.
 */
class KafkaCollectorOutboxPublisher(
    private val kafkaTemplate: KafkaTemplate<String, String>,
    private val topics: Map<CollectorOutboxEventType, String>
) : CollectorOutboxPublisherPort {

    override suspend fun publish(outbox: CollectorOutbox) {
        val topic = topics.getValue(outbox.eventType)

        try {
            kafkaTemplate.send(topic, outbox.partitionKey, outbox.payload).await()
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            throw CollectorOutboxPublishException(
                errorCode = CollectorOutboxErrorCode.OUTBOX_PUBLISH_FAILED,
                retryable = KafkaPublishFailureClassifier.isRetryable(error),
                detail = "topic=$topic, eventKey=${outbox.eventKey}",
                cause = error
            )
        }
    }
}
