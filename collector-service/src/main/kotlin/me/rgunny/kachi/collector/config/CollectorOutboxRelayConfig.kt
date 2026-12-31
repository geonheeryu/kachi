package me.rgunny.kachi.collector.config

import java.time.Clock
import me.rgunny.kachi.collector.adapter.inbound.outbox.CollectorOutboxRelaySettings
import me.rgunny.kachi.collector.application.port.inbound.outbox.RelayCollectorOutboxUseCase
import me.rgunny.kachi.collector.application.port.outbound.outbox.CollectorOutboxPersistencePort
import me.rgunny.kachi.collector.application.port.outbound.outbox.CollectorOutboxPublisherPort
import me.rgunny.kachi.collector.application.service.outbox.CollectorOutboxRelayPolicy
import me.rgunny.kachi.collector.application.service.outbox.RelayCollectorOutboxService
import org.springframework.beans.factory.ObjectProvider
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration

/**
 * relay가 켜져 있을 때만 relay 유스케이스와 실행 정책을 조립하는 설정.
 */
@Configuration
@ConditionalOnProperty(
    prefix = CollectorOutboxRelayProperties.PREFIX,
    name = ["enabled"],
    havingValue = "true"
)
class CollectorOutboxRelayConfig {

    @Bean
    fun aiOutboxRelayPolicy(properties: CollectorOutboxRelayProperties): CollectorOutboxRelayPolicy {
        return properties.toPolicy()
    }

    @Bean
    fun collectorOutboxRelaySettings(properties: CollectorOutboxRelayProperties): CollectorOutboxRelaySettings {
        return CollectorOutboxRelaySettings(
            publisherId = properties.publisherId,
            fixedDelay = properties.fixedDelay,
            initialDelay = properties.initialDelay,
            batchSize = properties.batchSize,
            publishingVisibilityTimeout = properties.publishingVisibilityTimeout
        )
    }

    @Bean
    fun relayCollectorOutboxUseCase(
        outboxPersistencePort: CollectorOutboxPersistencePort,
        publisherPort: ObjectProvider<CollectorOutboxPublisherPort>,
        policy: CollectorOutboxRelayPolicy,
        clock: Clock
    ): RelayCollectorOutboxUseCase {
        val publisher = checkNotNull(publisherPort.ifAvailable) { NO_PUBLISH_TARGET_MESSAGE }

        return RelayCollectorOutboxService(
            outboxPersistencePort = outboxPersistencePort,
            publisherPort = publisher,
            policy = policy,
            clock = clock
        )
    }

    companion object {
        const val NO_PUBLISH_TARGET_MESSAGE =
            "outbox relay가 켜져 있으나 발행 어댑터가 없습니다. " +
                "${CollectorEventsProperties.PREFIX}.enabled를 켜거나 ${CollectorOutboxRelayProperties.PREFIX}.enabled를 끄십시오"
    }
}
