package me.rgunny.kachi.ai.config

import me.rgunny.kachi.ai.domain.llm.StorySummaryPrompt
import me.rgunny.kachi.ai.domain.story.SummaryRoundPolicy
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

    @Bean
    fun summaryRoundPolicy(properties: StorySummaryProperties): SummaryRoundPolicy {
        require(properties.maxArticlesPerLlmCall <= StorySummaryPrompt.MAX_ARTICLES) {
            "${StorySummaryProperties.PREFIX}.max-articles-per-llm-call은 프롬프트의 상한 " +
                "${StorySummaryPrompt.MAX_ARTICLES} 이하여야 합니다: ${properties.maxArticlesPerLlmCall}"
        }

        return SummaryRoundPolicy(
            maxArticlesPerStep = properties.maxArticlesPerLlmCall,
            singleFailureThreshold = properties.exclusion.singleFailureThreshold,
            maxExclusionsPerRound = properties.exclusion.maxPerRound,
            maxConsecutiveRestarts = properties.maxConsecutiveRestarts
        )
    }
}
