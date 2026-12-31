package me.rgunny.kachi.ai.config

import java.time.Clock
import me.rgunny.kachi.ai.adapter.inbound.outbox.AiOutboxRelaySettings
import me.rgunny.kachi.ai.application.port.inbound.outbox.RelayAiOutboxUseCase
import me.rgunny.kachi.ai.application.port.outbound.outbox.AiOutboxPersistencePort
import me.rgunny.kachi.ai.application.port.outbound.outbox.AiOutboxPublisherPort
import me.rgunny.kachi.ai.application.service.outbox.AiOutboxRelayPolicy
import me.rgunny.kachi.ai.application.service.outbox.RelayAiOutboxService
import org.springframework.beans.factory.ObjectProvider
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration

/**
 * relay가 켜져 있을 때만 relay 유스케이스와 실행 정책을 조립하는 설정.
 */
@Configuration
@ConditionalOnProperty(
    prefix = AiOutboxRelayProperties.PREFIX,
    name = ["enabled"],
    havingValue = "true"
)
class AiOutboxRelayConfig {

    @Bean
    fun aiOutboxRelayPolicy(properties: AiOutboxRelayProperties): AiOutboxRelayPolicy {
        return properties.toPolicy()
    }

    @Bean
    fun aiOutboxRelaySettings(properties: AiOutboxRelayProperties): AiOutboxRelaySettings {
        return AiOutboxRelaySettings(
            publisherId = properties.publisherId,
            fixedDelay = properties.fixedDelay,
            initialDelay = properties.initialDelay,
            batchSize = properties.batchSize,
            publishingVisibilityTimeout = properties.publishingVisibilityTimeout
        )
    }

    @Bean
    fun relayAiOutboxUseCase(
        outboxPersistencePort: AiOutboxPersistencePort,
        publisherPort: ObjectProvider<AiOutboxPublisherPort>,
        policy: AiOutboxRelayPolicy,
        clock: Clock
    ): RelayAiOutboxUseCase {
        val publisher = checkNotNull(publisherPort.ifAvailable) { NO_PUBLISH_TARGET_MESSAGE }

        return RelayAiOutboxService(
            outboxPersistencePort = outboxPersistencePort,
            publisherPort = publisher,
            policy = policy,
            clock = clock
        )
    }

    companion object {
        const val NO_PUBLISH_TARGET_MESSAGE =
            "outbox relay가 켜져 있으나 발행 어댑터가 없습니다. " +
                "${AiEventsProperties.PREFIX}.enabled를 켜거나 ${AiOutboxRelayProperties.PREFIX}.enabled를 끄십시오"
    }
}
