package me.rgunny.kachi.ai.config

import me.rgunny.kachi.ai.adapter.monitoring.MeteredAiStoryArticlePersistencePort
import me.rgunny.kachi.ai.adapter.monitoring.StoryArticleMetrics
import me.rgunny.kachi.ai.adapter.outbound.persistence.story.AiStoryArticlePersistenceAdapter
import me.rgunny.kachi.ai.application.port.outbound.story.AiStoryArticlePersistencePort
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import org.springframework.context.annotation.Primary

/**
 * 기사 사본의 수를 세는 저장소를 조립하는 설정.
 */
@Configuration
class StoryArticleConfig {

    @Bean
    @Primary
    fun meteredAiStoryArticlePersistencePort(
        adapter: AiStoryArticlePersistenceAdapter,
        metrics: StoryArticleMetrics
    ): AiStoryArticlePersistencePort {
        return MeteredAiStoryArticlePersistencePort(delegate = adapter, metrics = metrics)
    }
}
