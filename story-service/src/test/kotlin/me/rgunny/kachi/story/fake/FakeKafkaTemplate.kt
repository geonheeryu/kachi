package me.rgunny.kachi.story.fake

import java.util.concurrent.CompletableFuture
import org.apache.kafka.clients.producer.ProducerRecord
import org.apache.kafka.clients.producer.RecordMetadata
import org.apache.kafka.common.TopicPartition
import org.springframework.kafka.core.DefaultKafkaProducerFactory
import org.springframework.kafka.core.KafkaProducerException
import org.springframework.kafka.core.KafkaTemplate
import org.springframework.kafka.support.SendResult

/**
 * 보낸 레코드를 기록하고 레코드별로 지정한 실패를 돌려주는 KafkaTemplate.
 */
class FakeKafkaTemplate : KafkaTemplate<String, String>(DefaultKafkaProducerFactory<String, String>(emptyMap())) {
    val sent: MutableList<SentKafkaRecord> = mutableListOf()
    var failureFor: (SentKafkaRecord) -> Throwable? = { null }

    override fun send(topic: String, key: String, data: String?): CompletableFuture<SendResult<String, String>> {
        val record = SentKafkaRecord(topic = topic, key = key, value = requireNotNull(data))
        sent.add(record)

        val producerRecord = ProducerRecord(topic, key, data)
        val failure = failureFor(record)
            ?: return CompletableFuture.completedFuture(
                SendResult(producerRecord, RecordMetadata(TopicPartition(topic, 0), 0, 0, 0, 0, 0))
            )

        return CompletableFuture.failedFuture(KafkaProducerException(producerRecord, "Failed to send", failure))
    }
}
