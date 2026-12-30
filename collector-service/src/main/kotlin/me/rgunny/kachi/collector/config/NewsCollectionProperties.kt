package me.rgunny.kachi.collector.config

import me.rgunny.kachi.collector.application.service.CollectNewsPolicy
import org.springframework.boot.context.properties.ConfigurationProperties
import java.time.Duration

/**
 * 뉴스 수집 정책 설정.
 */
@ConfigurationProperties(prefix = NewsCollectionProperties.PREFIX)
data class NewsCollectionProperties(
    val maxAge: Duration
) {
    fun toPolicy(): CollectNewsPolicy {
        return CollectNewsPolicy(maxAge = maxAge)
    }

    companion object {
        const val PREFIX = "kachi.collector.news"
    }
}
