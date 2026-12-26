package me.rgunny.kachi.ai.config

import java.time.Duration
import org.springframework.boot.context.properties.ConfigurationProperties

/**
 * 요약을 기다리는 story와 격리된 story를 측정하는 주기 작업 설정.
 */
@ConfigurationProperties(prefix = AiStoryBacklogSchedulerProperties.PREFIX)
data class AiStoryBacklogSchedulerProperties(
    val fixedDelay: Duration,
    val initialDelay: Duration
) {
    companion object {
        const val PREFIX = "kachi.ai.scheduler.story-backlog"
    }
}
