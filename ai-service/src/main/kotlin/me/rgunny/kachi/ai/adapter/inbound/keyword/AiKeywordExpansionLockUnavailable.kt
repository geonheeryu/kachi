package me.rgunny.kachi.ai.adapter.inbound.keyword

/**
 * lock을 확인할 수 없어 키워드 확장을 시작하지 않은 결과.
 */
data class AiKeywordExpansionLockUnavailable(
    val cause: Throwable
) : AiKeywordExpansionExecutionResult
