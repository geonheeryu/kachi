package me.rgunny.kachi.notification.routing.application.port.inbound.routing.model

/**
 * 요약에서 제외한 기사.
 */
data class ExcludedArticle(
    val title: String,
    val source: String,
    val url: String,
    val reason: ArticleExclusionReason,
    val attempts: List<LlmAttempt>,
)
