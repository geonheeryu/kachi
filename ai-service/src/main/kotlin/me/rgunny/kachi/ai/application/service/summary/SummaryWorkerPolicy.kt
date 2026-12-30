package me.rgunny.kachi.ai.application.service.summary

import java.time.Duration
import java.time.Instant
import me.rgunny.kachi.ai.domain.story.AiStory
import me.rgunny.kachi.ai.domain.story.SummaryRetryPolicy

/**
 * 워커가 story 하나를 맡아 요약하는 기준.
 *
 * @property claimLease 묶음 하나를 저장할 때마다 다시 세는, 맡은 표시의 유효 시간
 * @property maxClaimDuration 한 번 맡은 story를 이어서 진행하는 시간의 상한
 * @property maxStepsPerClaim 한 번 맡은 story에서 진행하는 묶음 수의 상한
 */
data class SummaryWorkerPolicy(
    val claimLease: Duration,
    val maxClaimDuration: Duration,
    val maxStepsPerClaim: Int,
    val retry: SummaryRetryPolicy
) {
    init {
        require(claimLease.isPositive) { "worker.claim-lease는 0보다 커야 합니다: $claimLease" }
        require(maxClaimDuration.isPositive) { "worker.max-claim-duration은 0보다 커야 합니다: $maxClaimDuration" }
        require(maxStepsPerClaim >= 1) { "worker.max-steps-per-claim은 1 이상이어야 합니다: $maxStepsPerClaim" }
    }

    /**
     * 진행한 [story]의 맡은 시한을 [now]부터 다시 세는 함수.
     */
    fun extend(story: AiStory, now: Instant): AiStory = story.extendClaim(now.plus(claimLease))
}
