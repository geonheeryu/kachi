package me.rgunny.kachi.story.application.port.inbound.split.model

import me.rgunny.kachi.story.domain.NewsId
import me.rgunny.kachi.story.domain.StoryId

/**
 * [newsIds]의 기사를 [storyId]에서 새 story로 떼어 내는 명령.
 */
data class SplitStoryCommand(
    val storyId: StoryId,
    val newsIds: List<NewsId>
)
