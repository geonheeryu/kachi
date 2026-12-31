package me.rgunny.kachi.ai.contract

import java.time.Instant

/**
 * 요약에서 제외한 기사 한 건의 계약.
 */
data class AiExcludedStoryArticle(
    val newsId: String,
    val title: String,
    val source: String,
    val url: String,
    val reason: AiStoryArticleExclusionReason,
    val excludedAt: Instant,
    /** 모델 후보별 시도(응답으로 요약 초안을 만들지 못한 실패면 빈 목록). */
    val attempts: List<AiLlmAttempt>
)
