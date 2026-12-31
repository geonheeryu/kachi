package me.rgunny.kachi.ai.config

import me.rgunny.kachi.ai.adapter.outbound.outbox.KafkaAiOutboxPublisher
import me.rgunny.kachi.ai.application.port.outbound.outbox.AiOutboxPublisherPort
import me.rgunny.kachi.ai.domain.outbox.AiOutboxEventType
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import org.springframework.kafka.core.KafkaTemplate

/**
 * 이벤트 발행이 켜져 있을 때만 Kafka 발행 어댑터를 조립하는 설정.
 */
@Configuration
@ConditionalOnProperty(
    prefix = AiEventsProperties.PREFIX,
    name = ["enabled"],
    havingValue = "true"
)
class AiEventsConfig {

    @Bean
    fun kafkaAiOutboxPublisher(
        kafkaTemplate: KafkaTemplate<String, String>,
        properties: AiEventsProperties
    ): AiOutboxPublisherPort {
        return KafkaAiOutboxPublisher(
            kafkaTemplate = kafkaTemplate,
            topics = AiOutboxEventType.entries.associateWith(properties::topicOf)
        )
    }
}
