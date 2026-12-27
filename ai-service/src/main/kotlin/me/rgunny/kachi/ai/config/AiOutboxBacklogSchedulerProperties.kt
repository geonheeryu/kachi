package me.rgunny.kachi.ai.config

import java.time.Duration
import org.springframework.boot.context.properties.ConfigurationProperties

/**
 * outbox 발행 대기를 측정하는 주기 작업 설정.
 */
@ConfigurationProperties(prefix = AiOutboxBacklogSchedulerProperties.PREFIX)
data class AiOutboxBacklogSchedulerProperties(
    val fixedDelay: Duration,
    val initialDelay: Duration
) {
    companion object {
        const val PREFIX = "kachi.ai.outbox.backlog"
    }
}
