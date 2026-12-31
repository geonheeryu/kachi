package me.rgunny.kachi.collector.contract

import java.time.Instant

/**
 * collector-service가 기사 한 건을 저장했음을 알릴 때 사용하는 이벤트 계약.
 */
data class CollectorNewsCollectedEvent(
    val schemaVersion: Int = CURRENT_SCHEMA_VERSION,
    val newsId: String,
    val source: CollectorNewsSource,
    val title: String,
    val excerpt: String,
    val url: String,
    val language: String,
    val publishedAt: Instant,
    val collectedAt: Instant,
    val matchedKeywords: List<String>
) {
    companion object {
        const val CURRENT_SCHEMA_VERSION = 1
    }
}
