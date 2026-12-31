package me.rgunny.kachi.ai.application.port.inbound.story.model

/**
 * 최신 버전부터 담은 story 요약 버전 조회 결과.
 */
data class FindStorySummariesResult(
    val summaries: List<StorySummarySnapshot>
)
