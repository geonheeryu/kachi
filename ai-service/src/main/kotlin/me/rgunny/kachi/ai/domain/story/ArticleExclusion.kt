package me.rgunny.kachi.ai.domain.story

import java.time.Instant
import me.rgunny.kachi.ai.domain.llm.LlmAttempt

/**
 * 기사 한 건을 요약에서 제외한 기록.
 *
 * @property attempts 마지막 호출의 모델 후보별 시도(초안을 만들지 못한 실패면 빈 목록)
 */
data class ArticleExclusion(
    val reason: ArticleExclusionReason,
    val excludedAt: Instant,
    val attempts: List<LlmAttempt>
)
