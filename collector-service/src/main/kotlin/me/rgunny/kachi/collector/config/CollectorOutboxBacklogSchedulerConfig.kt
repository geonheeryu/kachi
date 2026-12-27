package me.rgunny.kachi.collector.config

import me.rgunny.kachi.collector.adapter.inbound.scheduler.CollectorOutboxBacklogSchedulerSettings
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration

/**
 * outbox 발행 대기 측정 설정을 scheduler가 보는 Settings로 조립하는 설정.
 */
@Configuration
class CollectorOutboxBacklogSchedulerConfig {

    @Bean
    fun collectorOutboxBacklogSchedulerSettings(
        properties: CollectorOutboxBacklogSchedulerProperties
    ): CollectorOutboxBacklogSchedulerSettings {
        return CollectorOutboxBacklogSchedulerSettings(
            fixedDelay = properties.fixedDelay,
            initialDelay = properties.initialDelay
        )
    }
}
