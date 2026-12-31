package me.rgunny.kachi.story.config

import java.time.Clock
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration

/**
 * story-service 공통 빈.
 */
@Configuration
class StoryApplicationConfig {

    @Bean
    fun clock(): Clock {
        return Clock.systemUTC()
    }
}
