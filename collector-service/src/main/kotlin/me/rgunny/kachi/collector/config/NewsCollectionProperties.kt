package me.rgunny.kachi.collector.config

import me.rgunny.kachi.collector.application.service.CollectNewsPolicy
import org.springframework.boot.context.properties.ConfigurationProperties
import java.time.Duration

/**
 * 뉴스 수집 정책 설정.
 *
 * 값 검증은 [CollectNewsPolicy]가 한다.
 */
@ConfigurationProperties(prefix = NewsCollectionProperties.PREFIX)
data class NewsCollectionProperties(
    val maxAge: Duration
) {
    companion object {
        const val PREFIX = "kachi.collector.news"
    }

    fun toPolicy(): CollectNewsPolicy {
        return CollectNewsPolicy(maxAge = maxAge)
    }
}
