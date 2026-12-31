package me.rgunny.kachi.story.application.port.inbound.split.model

import me.rgunny.kachi.story.domain.NewsId
import me.rgunny.kachi.story.domain.StoryId

/**
 * 분리 요청 하나.
 */
data class HandleSplitRequestCommand(
    val requestId: String,
    val storyId: StoryId,
    val newsIds: List<NewsId>
) {
    init {
        require(requestId.isNotBlank()) { "requestId는 빈 값일 수 없습니다" }
        require(newsIds.isNotEmpty()) { "분리 요청은 기사를 하나 이상 가져야 합니다: storyId=${storyId.value}" }
    }
}
