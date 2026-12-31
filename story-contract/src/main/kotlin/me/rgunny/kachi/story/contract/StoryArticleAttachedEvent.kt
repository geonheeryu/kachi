package me.rgunny.kachi.story.contract

import java.time.Instant

/**
 * story-service가 기사 한 건을 story에 붙였음을 기사 내용, 붙인 뒤 story의 값과 함께 알리는 이벤트 계약.
 */
data class StoryArticleAttachedEvent(
    val schemaVersion: Int = CURRENT_SCHEMA_VERSION,
    val storyId: String,
    val newsId: String,
    val title: String,
    val excerpt: String,
    val url: String,
    val source: StoryArticleSource,
    val publishedAt: Instant,
    val collectedAt: Instant,
    val storyVersion: Long,
    val storyKeywords: List<String>,
    val storyArticleCount: Int,
    val attachedAt: Instant
) {
    companion object {
        const val CURRENT_SCHEMA_VERSION = 2
    }
}
