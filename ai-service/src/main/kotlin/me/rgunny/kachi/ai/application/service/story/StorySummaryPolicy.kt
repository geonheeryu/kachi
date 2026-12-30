package me.rgunny.kachi.ai.application.service.story

import java.time.Duration
import java.time.Instant
import me.rgunny.kachi.ai.application.port.outbound.story.model.SummaryDueCondition
import me.rgunny.kachi.ai.domain.llm.StorySummaryPrompt
import me.rgunny.kachi.ai.domain.story.AiStory

/**
 * story를 언제 요약할지 정하는 기준.
 *
 * @property minNewArticles 대기 상한을 기다리지 않고 요약하는 미요약 기사 수
 * @property minInterval 마지막 버전 뒤 다음 버전을 만들기까지의 최소 간격
 * @property firstMaxWait 버전이 없는 story의 대기 상한
 * @property maxWait 버전이 있는 story의 대기 상한
 */
class StorySummaryPolicy(
    val minNewArticles: Int,
    val minInterval: Duration,
    val firstMaxWait: Duration,
    val maxWait: Duration,
    val maxArticlesPerVersion: Int
) {
    init {
        require(minNewArticles >= 1) { "min-new-articles는 1 이상이어야 합니다: $minNewArticles" }
        require(minInterval.isPositive && minInterval <= maxWait) {
            "min-interval은 0보다 크고 max-wait 이하여야 합니다: $minInterval"
        }
        require(firstMaxWait.isPositive) { "first-max-wait는 0보다 커야 합니다: $firstMaxWait" }
        require(maxArticlesPerVersion in 1..StorySummaryPrompt.MAX_ARTICLES) {
            "max-articles-per-version은 1 이상 ${StorySummaryPrompt.MAX_ARTICLES} 이하여야 합니다: $maxArticlesPerVersion"
        }
    }

    /**
     * 기사 기록이나 병합 직후 그 자리에서 요약할지 판정하는 함수.
     */
    fun requiresImmediateSummary(story: AiStory, now: Instant): Boolean {
        if (story.merged || story.pendingCount < minNewArticles) {
            return false
        }
        val latestVersionAt = story.latestVersionAt ?: return true

        return latestVersionAt <= now.minus(minInterval)
    }

    /**
     * 주기 작업이 지금 요약할 story인지 판정하는 함수.
     *
     * 격리 여부는 보지 않는다.
     */
    fun isDue(story: AiStory, now: Instant): Boolean {
        val oldestPendingAt = story.oldestPendingAt
        if (story.merged || oldestPendingAt == null) {
            return false
        }
        val waitedOut = story.latestVersionAt?.let { it <= now.minus(maxWait) }
            ?: (oldestPendingAt <= now.minus(firstMaxWait))

        return waitedOut || requiresImmediateSummary(story, now)
    }

    /**
     * 주기 작업이 요약할 story를 찾는 조건을 만드는 함수.
     */
    fun dueCondition(now: Instant): SummaryDueCondition {
        return SummaryDueCondition(
            firstWaitedSince = now.minus(firstMaxWait),
            waitedSince = now.minus(maxWait),
            fullSince = now.minus(minInterval),
            minNewArticles = minNewArticles
        )
    }
}
