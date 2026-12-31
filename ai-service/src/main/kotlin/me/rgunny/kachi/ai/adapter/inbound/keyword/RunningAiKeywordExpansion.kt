package me.rgunny.kachi.ai.adapter.inbound.keyword

import java.time.Instant

/**
 * 현재 인스턴스에서 실행 중인 키워드 확장 작업의 최소 메타데이터.
 */
data class RunningAiKeywordExpansion(
    val startedAt: Instant
)
