package me.rgunny.kachi.ai.application.port.outbound.story.model

import java.time.Instant
import java.util.UUID

/**
 * 제외 시각의 내림차순으로 읽은 마지막 기사의 위치.
 *
 * 제외 시각이 같으면 [newsId]의 내림차순이다.
 */
data class ExcludedArticleCursor(
    val excludedAt: Instant,
    val newsId: UUID
)
