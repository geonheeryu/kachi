package me.rgunny.kachi.story.contract

import java.time.Instant

/**
 * story-service가 [mergedStoryId]를 [storyId]에 흡수했음을 흡수한 story의 병합 뒤 값과 함께 알리는 이벤트 계약.
 */
data class StoryMergedEvent(
    val schemaVersion: Int = CURRENT_SCHEMA_VERSION,
    val storyId: String,
    val mergedStoryId: String,
    val storyVersion: Long,
    val storyKeywords: List<String>,
    val storyArticleCount: Int,
    val mergedAt: Instant
) {
    companion object {
        const val CURRENT_SCHEMA_VERSION = 2
    }
}
