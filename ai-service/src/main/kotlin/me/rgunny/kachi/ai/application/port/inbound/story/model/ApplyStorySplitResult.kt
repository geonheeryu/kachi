package me.rgunny.kachi.ai.application.port.inbound.story.model

import me.rgunny.kachi.ai.domain.story.StoryId

/**
 * story 분리 반영의 결과.
 */
data class ApplyStorySplitResult(
    val storyId: StoryId,
    val movedCount: Int,
    val answeredRequestCount: Int
)
