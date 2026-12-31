package me.rgunny.kachi.ai.config

import me.rgunny.kachi.ai.domain.story.SummarySchedulePolicy
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration

/**
 * story 요약 정책을 조립하는 설정.
 */
@Configuration
class StorySummaryConfig {

    @Bean
    fun summarySchedulePolicy(properties: StorySummaryProperties): SummarySchedulePolicy {
        return SummarySchedulePolicy(
            minNewArticles = properties.minNewArticles,
            minInterval = properties.minInterval,
            maxWait = properties.maxWait,
            firstMaxWait = properties.firstMaxWait
        )
    }
}
