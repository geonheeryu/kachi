package me.rgunny.kachi.ai.config

import java.time.Duration
import org.springframework.boot.context.properties.ConfigurationProperties

/**
 * story 요약 설정.
 */
@ConfigurationProperties(prefix = StorySummaryProperties.PREFIX)
data class StorySummaryProperties(
    val minNewArticles: Int,
    val minInterval: Duration,
    val firstMaxWait: Duration,
    val maxWait: Duration,
    val maxArticlesPerLlmCall: Int,
    val exclusion: ArticleExclusionProperties,
    val maxConsecutiveRestarts: Int,
    val worker: SummaryWorkerProperties
) {
    companion object {
        const val PREFIX = "kachi.ai.story-summary"
    }
}
