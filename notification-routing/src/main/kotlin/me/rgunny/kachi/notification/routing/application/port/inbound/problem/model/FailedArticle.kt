package me.rgunny.kachi.notification.routing.application.port.inbound.problem.model

/**
 * 요약에 실패해 story 격리를 일으킨 기사.
 */
data class FailedArticle(
    val title: String,
    val source: String,
    val url: String,
    val attempts: List<LlmAttempt>,
)
