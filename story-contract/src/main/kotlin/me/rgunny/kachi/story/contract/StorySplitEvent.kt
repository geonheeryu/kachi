package me.rgunny.kachi.story.contract

import java.time.Instant

/**
 * story-service가 story 하나의 기사 일부를 새 story로 떼어 냈음을 알릴 때 사용하는 이벤트 계약.
 *
 * [storyId]가 원 story, [newStoryId]가 떼어 낸 기사로 연 story, [newsIds]가 옮긴 기사다.
 * 레코드 키는 원 storyId다.
 * [storyVersion], [storyKeywords], [storyArticleCount]는 원 story의 분리 뒤 값이다.
 * [newStoryVersion], [newStoryKeywords], [newStoryArticleCount]는 새 story의 분리 뒤 값이다.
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
