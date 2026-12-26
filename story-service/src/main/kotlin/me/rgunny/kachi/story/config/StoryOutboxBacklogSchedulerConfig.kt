package me.rgunny.kachi.story.config

import me.rgunny.kachi.story.adapter.inbound.scheduler.StoryOutboxBacklogSchedulerSettings
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration

/**
 * outbox 발행 대기 측정 설정을 scheduler가 보는 Settings로 조립하는 설정.
 */
@Configuration
class StoryOutboxBacklogSchedulerConfig {

    @Bean
    fun storyOutboxBacklogSchedulerSettings(
        properties: StoryOutboxBacklogSchedulerProperties
    ): StoryOutboxBacklogSchedulerSettings {
        return StoryOutboxBacklogSchedulerSettings(
            fixedDelay = properties.fixedDelay,
            initialDelay = properties.initialDelay
        )
    }
}
