package me.rgunny.kachi.notification.routing.application.port.inbound.routing.model

/**
 * 요약 본문에 표시하는 감성.
 */
enum class SummarySentiment(val label: String) {
    POSITIVE("긍정"),
    NEUTRAL("중립"),
    NEGATIVE("부정"),
    UNKNOWN("미분류"),
}
