package me.rgunny.kachi.ai.config

import me.rgunny.kachi.ai.adapter.monitoring.MeteredSummarizeStoryUseCase
import me.rgunny.kachi.ai.adapter.monitoring.StorySummaryMetrics
import me.rgunny.kachi.ai.application.port.inbound.story.SummarizeStoryUseCase
import me.rgunny.kachi.ai.application.service.story.StorySummaryPolicy
import me.rgunny.kachi.ai.application.service.story.SummarizeStoryService
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import org.springframework.context.annotation.Primary

/**
 * story 요약의 정책과 결과를 기록하는 유스케이스를 조립하는 설정.
 */
@Configuration
class StorySummaryConfig {

    @Bean
    fun storySummaryPolicy(properties: StorySummaryProperties): StorySummaryPolicy {
        return StorySummaryPolicy(
            minNewArticles = properties.minNewArticles,
            maxWait = properties.maxWait,
            maxArticlesPerVersion = properties.maxArticlesPerVersion
        )
    }

    /**
     * 요약 결과를 지표로 기록하는 요약 유스케이스를 만드는 함수.
     */
    @Bean
    @Primary
    fun meteredSummarizeStoryUseCase(
        service: SummarizeStoryService,
        metrics: StorySummaryMetrics
    ): SummarizeStoryUseCase {
        return MeteredSummarizeStoryUseCase(delegate = service, metrics = metrics)
    }
}
