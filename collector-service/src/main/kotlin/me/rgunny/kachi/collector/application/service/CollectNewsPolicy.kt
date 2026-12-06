package me.rgunny.kachi.collector.application.service

import java.time.Duration
import java.time.Instant

/**
 * 수집 시점에 저장할 기사를 고르는 정책.
 *
 * [maxAge]는 0보다 커야 한다.
 * 판정 근거는 docs/decisions/032-collector-기사-이벤트-발행과-collector-contract.md 를 참고한다.
 */
data class CollectNewsPolicy(
    val maxAge: Duration
) {
    init {
        require(!maxAge.isNegative && !maxAge.isZero) {
            "수집 기사 나이 상한은 양수여야 합니다: maxAge=$maxAge"
        }
    }

    /**
     * 발행 뒤 [collectedAt]까지 [maxAge] 이하로 지났으면 true를 돌려준다.
     *
     * [publishedAt]이 [collectedAt]보다 뒤면 지난 시간과 무관하게 true다.
     */
    fun accepts(publishedAt: Instant, collectedAt: Instant): Boolean {
        return Duration.between(publishedAt, collectedAt) <= maxAge
    }
}
