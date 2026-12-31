package me.rgunny.kachi.story.application.port.inbound.split.model

import me.rgunny.kachi.story.domain.Story

/**
 * 분리가 끝난 뒤의 두 story와 옮긴 기사 수.
 */
data class SplitStoryResult(
    val original: Story,
    val newStory: Story,
    val movedArticleCount: Int
)
