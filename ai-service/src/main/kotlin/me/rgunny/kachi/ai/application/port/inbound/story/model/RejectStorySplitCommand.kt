package me.rgunny.kachi.ai.application.port.inbound.story.model

import java.util.UUID
import me.rgunny.kachi.ai.domain.story.SplitRejectionReason
import me.rgunny.kachi.ai.domain.story.StoryId

/**
 * 분리 요청 [requestId]의 거절을 [newsIds]의 기사에 반영하라는 명령.
 */
data class RejectStorySplitCommand(
    val storyId: StoryId,
    val requestId: String,
    val newsIds: List<UUID>,
    val reason: SplitRejectionReason
) {
    init {
        require(requestId.isNotBlank()) { "분리 요청의 식별자는 빈 값일 수 없습니다" }
        require(newsIds.isNotEmpty()) { "거절된 기사는 하나 이상이어야 합니다: $requestId" }
    }
}
