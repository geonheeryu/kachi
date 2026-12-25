package me.rgunny.kachi.collector.config

import java.time.Duration
import org.springframework.boot.context.properties.ConfigurationProperties

/**
 * outbox 밀림을 측정하는 주기 작업 설정.
 */
@ConfigurationProperties(prefix = CollectorOutboxBacklogSchedulerProperties.PREFIX)
data class CollectorOutboxBacklogSchedulerProperties(
    val fixedDelay: Duration,
    val initialDelay: Duration
) {
    companion object {
        const val PREFIX = "kachi.collector.outbox.backlog"
    }
}
