package me.rgunny.kachi.story.config

import java.time.Duration
import org.springframework.boot.context.properties.ConfigurationProperties

/**
 * outbox 발행 대기를 측정하는 주기 작업 설정.
 */
@ConfigurationProperties(prefix = StoryOutboxBacklogSchedulerProperties.PREFIX)
data class StoryOutboxBacklogSchedulerProperties(
    val fixedDelay: Duration,
    val initialDelay: Duration
) {
    companion object {
        const val PREFIX = "kachi.story.outbox.backlog"
    }
}
