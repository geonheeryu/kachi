package me.rgunny.kachi.ai.application.port.inbound.story.model

import me.rgunny.kachi.ai.domain.story.StoryId

/**
 * 기사 사본 기록의 결과.
 */
data class RecordStoryArticleResult(
    val storyId: StoryId,
    val replayed: Boolean
)
