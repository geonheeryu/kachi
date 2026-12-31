package me.rgunny.kachi.ai.domain.story

import java.time.Duration
import java.time.Instant

/**
 * story를 언제 요약할지 정하는 기준.
 *
 * @property minNewArticles 대기 상한을 기다리지 않고 요약하는 미요약 기사 수
 * @property minInterval 버전을 만든 뒤 다음 버전까지 두는 최소 간격
 * @property maxWait 미요약 기사가 모자란 story가 마지막 버전 뒤에 기다리는 상한
 * @property firstMaxWait 버전이 없는 story가 첫 기사 뒤에 기다리는 상한
 */
data class SummarySchedulePolicy(
    val minNewArticles: Int,
    val minInterval: Duration,
    val maxWait: Duration,
    val firstMaxWait: Duration
) {
    init {
        require(minNewArticles >= 1) { "min-new-articles는 1 이상이어야 합니다: $minNewArticles" }
        require(minInterval.isPositive) { "min-interval은 0보다 커야 합니다: $minInterval" }
        require(minInterval <= maxWait) { "min-interval은 max-wait 이하여야 합니다: $minInterval > $maxWait" }
        require(firstMaxWait.isPositive) { "first-max-wait는 0보다 커야 합니다: $firstMaxWait" }
    }

    /**
     * 요약할 시각을 계산하는 함수(미요약 기사가 없으면 null).
     */
    fun dueAt(
        pendingCount: Int,
        oldestPendingAt: Instant?,
        latestVersionAt: Instant?,
        now: Instant
    ): Instant? {
        if (pendingCount == 0 || oldestPendingAt == null) {
            return null
        }

        val enough = pendingCount >= minNewArticles
        return when {
            latestVersionAt == null && enough -> now
            latestVersionAt == null -> oldestPendingAt.plus(firstMaxWait)
            enough -> latestVersionAt.plus(minInterval)
            else -> latestVersionAt.plus(maxWait)
        }
    }
}
