package me.rgunny.kachi.ai.config

import java.time.Duration
import org.springframework.boot.context.properties.ConfigurationProperties

/**
 * story 요약 설정.
 *
 * 값 검증은 이 값들로 만드는 [me.rgunny.kachi.ai.domain.story.SummarySchedulePolicy]와
 * [me.rgunny.kachi.ai.domain.story.SummaryRoundPolicy]가 맡는다.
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
