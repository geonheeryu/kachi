package me.rgunny.kachi.ai.domain.story

import java.time.Instant
import me.rgunny.kachi.ai.domain.llm.LlmAttempt

/**
 * 기사 한 건을 요약에서 제외한 기록.
 *
 * @property attempts 마지막 호출의 모델 후보별 시도(호출의 실패로 제외한 것이 아니거나 초안을 만들지 못한 실패면 빈 목록)
 * @property acknowledgedAt 관리자가 되돌리지 않기로 확인한 시각(확인하지 않았으면 null)
 */
data class ArticleExclusion(
    val reason: ArticleExclusionReason,
    val excludedAt: Instant,
    val attempts: List<LlmAttempt>,
    val acknowledgedAt: Instant? = null
) {

    /**
     * 확인한 기록을 만드는 함수.
     *
     * 이미 확인한 기록이면 처음 확인한 시각을 그대로 둔다.
     */
    fun acknowledge(now: Instant): ArticleExclusion = if (acknowledgedAt == null) copy(acknowledgedAt = now) else this

    companion object {

        /**
         * 관리자가 직접 뺀 기록을 만드는 함수.
         *
         * 뺀 사람이 관리자라 따로 확인할 것이 없다.
         */
        fun manual(now: Instant): ArticleExclusion {
            return ArticleExclusion(
                reason = ArticleExclusionReason.MANUAL,
                excludedAt = now,
                attempts = emptyList(),
                acknowledgedAt = now
            )
        }
    }
}
