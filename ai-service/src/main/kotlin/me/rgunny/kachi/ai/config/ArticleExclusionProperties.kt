package me.rgunny.kachi.ai.config

/**
 * 요약하지 못하는 기사를 제외하는 기준의 설정.
 */
data class ArticleExclusionProperties(
    val singleFailureThreshold: Int,
    val maxPerRound: Int
)
