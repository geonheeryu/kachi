package me.rgunny.kachi.ai.adapter.outbound.persistence.story

import java.time.Instant

/**
 * 미요약 기사를 세는 집계의 결과 한 건.
 */
data class PendingArticlesDocument(
    val count: Int,
    val oldestAttachedAt: Instant
)
