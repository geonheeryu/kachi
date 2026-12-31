package me.rgunny.kachi.ai.adapter.outbound.outbox

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.future.await
import me.rgunny.kachi.ai.application.exception.AiOutboxErrorCode
import me.rgunny.kachi.ai.application.exception.AiOutboxPublishException
import me.rgunny.kachi.ai.application.port.outbound.outbox.AiOutboxPublisherPort
import me.rgunny.kachi.ai.domain.outbox.AiOutbox
import me.rgunny.kachi.ai.domain.outbox.AiOutboxEventType
import org.springframework.kafka.core.KafkaTemplate

/**
 * outbox 행 하나를 Kafka 레코드 하나로 발행하는 어댑터.
 *
 * producer는 delivery timeout까지 전송을 계속하므로 여기서 먼저 기다리기를 그만두면 같은 행이 두 번 발행될 수 있다.
 */
class KafkaAiOutboxPublisher(
    private val kafkaTemplate: KafkaTemplate<String, String>,
    private val topics: Map<AiOutboxEventType, String>
) : AiOutboxPublisherPort {

    override suspend fun publish(outbox: AiOutbox) {
        val topic = topics.getValue(outbox.eventType)

        try {
            kafkaTemplate.send(topic, outbox.partitionKey, outbox.payload).await()
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            throw AiOutboxPublishException(
                errorCode = AiOutboxErrorCode.OUTBOX_PUBLISH_FAILED,
                retryable = KafkaPublishFailureClassifier.isRetryable(error),
                detail = "topic=$topic, eventKey=${outbox.eventKey}",
                cause = error
            )
        }
    }
}
