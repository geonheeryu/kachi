package me.rgunny.kachi.story.contract

import java.time.Instant

/**
 * story-service가 story 하나의 기사 일부를 새 story로 떼어 냈음을 두 story의 분리 뒤 값과 함께 알리는 이벤트 계약.
 */
data class StorySplitEvent(
    val schemaVersion: Int = CURRENT_SCHEMA_VERSION,
    val storyId: String,
    val newStoryId: String,
    val newsIds: List<String>,
    val storyVersion: Long,
    val storyKeywords: List<String>,
    val storyArticleCount: Int,
    val newStoryVersion: Long,
    val newStoryKeywords: List<String>,
    val newStoryArticleCount: Int,
    val splitAt: Instant
) {
    companion object {
        const val CURRENT_SCHEMA_VERSION = 1
    }
}
