package me.rgunny.kachi.collector.config

import me.rgunny.kachi.collector.application.service.CollectNewsPolicy
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration

/**
 * 뉴스 수집 정책 조립 설정.
 */
@Configuration
class NewsCollectionConfig {

    @Bean
    fun collectNewsPolicy(properties: NewsCollectionProperties): CollectNewsPolicy {
        return properties.toPolicy()
    }
}
