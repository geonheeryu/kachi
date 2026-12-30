package me.rgunny.kachi.ai.domain.story

import java.time.Duration

/**
 * 일시 실패로 미룬 요약을 다시 시도하는 간격.
 *
 * 연속으로 실패할 때마다 [baseDelay]에서 두 배씩 늘어 [maxDelay]에서 멈춘다.
 */
data class SummaryRetryPolicy(
    val baseDelay: Duration,
    val maxDelay: Duration
) {
    init {
        require(baseDelay.isPositive) { "retry.base-delay는 0보다 커야 합니다: $baseDelay" }
        require(baseDelay <= maxDelay) { "retry.base-delay는 retry.max-delay 이하여야 합니다: $baseDelay > $maxDelay" }
    }

    /**
     * 앞서 연속으로 [attempts]번 미룬 story의 다음 간격을 구하는 함수.
     */
    fun delayAfter(attempts: Int): Duration {
        require(attempts >= 0) { "미룬 횟수는 0 이상이어야 합니다: $attempts" }

        var delay = baseDelay
        repeat(attempts) {
            if (delay >= maxDelay) {
                return maxDelay
            }
            delay = delay.multipliedBy(2)
        }

        return minOf(delay, maxDelay)
    }
}
