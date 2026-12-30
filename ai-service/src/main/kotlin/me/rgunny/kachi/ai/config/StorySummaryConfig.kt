package me.rgunny.kachi.ai.config

import me.rgunny.kachi.ai.adapter.monitoring.MeteredAiStoryArticlePersistencePort
import me.rgunny.kachi.ai.adapter.monitoring.MeteredSummarizeStoryUseCase
import me.rgunny.kachi.ai.adapter.monitoring.StoryArticleMetrics
import me.rgunny.kachi.ai.adapter.monitoring.StorySummaryMetrics
import me.rgunny.kachi.ai.adapter.outbound.persistence.story.AiStoryArticlePersistenceAdapter
import me.rgunny.kachi.ai.application.port.inbound.story.SummarizeStoryUseCase
import me.rgunny.kachi.ai.application.port.outbound.story.AiStoryArticlePersistencePort
import me.rgunny.kachi.ai.application.service.story.StorySummaryPolicy
import me.rgunny.kachi.ai.application.service.story.SummarizeStoryService
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import org.springframework.context.annotation.Primary

/**
 * story 요약의 정책, 기사 사본의 수를 세는 저장소, 요약의 결과를 세는 유스케이스를 조립하는 설정.
 */
@Configuration
class StorySummaryConfig {

    @Bean
    fun storySummaryPolicy(properties: StorySummaryProperties): StorySummaryPolicy {
        return StorySummaryPolicy(
            minNewArticles = properties.minNewArticles,
            minInterval = properties.minInterval,
            firstMaxWait = properties.firstMaxWait,
            maxWait = properties.maxWait,
            maxArticlesPerVersion = properties.maxArticlesPerVersion
        )
    }

    @Bean
    @Primary
    fun meteredSummarizeStoryUseCase(
        service: SummarizeStoryService,
        metrics: StorySummaryMetrics
    ): SummarizeStoryUseCase {
        return MeteredSummarizeStoryUseCase(delegate = service, metrics = metrics)
    }

    @Bean
    @Primary
    fun meteredAiStoryArticlePersistencePort(
        adapter: AiStoryArticlePersistenceAdapter,
        metrics: StoryArticleMetrics
    ): AiStoryArticlePersistencePort {
        return MeteredAiStoryArticlePersistencePort(delegate = adapter, metrics = metrics)
    }
}
