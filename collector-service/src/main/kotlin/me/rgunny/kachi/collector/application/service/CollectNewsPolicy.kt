package me.rgunny.kachi.collector.application.service

import java.time.Duration
import java.time.Instant

/**
 * 수집 시점에 저장할 기사를 고르는 정책.
 *
 * [maxAge]가 story-service의 `kachi.story.lifecycle.close-after`보다 길면, 기사가 연 story가 바로 닫힌다.
 */
data class CollectNewsPolicy(
    val maxAge: Duration
) {
    init {
        require(!maxAge.isNegative && !maxAge.isZero) {
            "저장할 기사의 발행 뒤 경과 시간 상한은 양수여야 합니다: maxAge=$maxAge"
        }
    }

    /**
     * 발행된 뒤 지난 시간으로 기사를 저장할지 판정하는 함수.
     */
    fun accepts(publishedAt: Instant, collectedAt: Instant): Boolean {
        return Duration.between(publishedAt, collectedAt) <= maxAge
    }
}
