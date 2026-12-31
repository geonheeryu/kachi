package me.rgunny.kachi.notification.routing.application.port.inbound.problem.model

import java.time.Instant

/**
 * story 격리 1건의 라우팅 입력 모델(기사 한 건으로 좁혀지지 않은 격리면 [article]이, 미요약 기사가 없으면 [oldestPendingAt]이 null).
 */
data class RouteQuarantineCommand(
    val quarantineId: String,
    val storyId: String,
    val reason: StoryQuarantineReason,
    val keywords: List<String>,
    val article: FailedArticle?,
    val pendingArticleCount: Int,
    val oldestPendingAt: Instant?,
    val excludedArticles: List<ExcludedArticle>,
    val quarantinedAt: Instant,
) {
    init {
        require(quarantineId.isNotBlank()) { "quarantineId must not be blank" }
        require(storyId.isNotBlank()) { "storyId must not be blank" }
        require(pendingArticleCount >= 0) { "pendingArticleCount must not be negative" }
    }
}
