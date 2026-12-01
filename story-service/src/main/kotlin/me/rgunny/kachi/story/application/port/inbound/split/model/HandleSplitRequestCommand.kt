package me.rgunny.kachi.story.application.port.inbound.split.model

import me.rgunny.kachi.story.domain.NewsId
import me.rgunny.kachi.story.domain.StoryId

/**
 * 분리 요청 하나.
 *
 * [requestId]는 발행자가 정한 요청 식별자이고 형식을 해석하지 않는다.
 * [newsIds]는 [storyId]에서 떼어 달라고 요청한 기사다.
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
