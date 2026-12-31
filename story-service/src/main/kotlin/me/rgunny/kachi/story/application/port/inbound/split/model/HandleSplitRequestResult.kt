package me.rgunny.kachi.story.application.port.inbound.split.model

import me.rgunny.kachi.story.domain.SplitRejectionReason
import me.rgunny.kachi.story.domain.StoryId

/**
 * 분리 요청 하나를 처리한 결과(옮긴 기사가 없거나 이미 처리한 요청이면 [newStoryId]는 null).
 */
data class HandleSplitRequestResult(
    val newStoryId: StoryId?,
    val movedArticleCount: Int,
    val rejectedArticleCounts: Map<SplitRejectionReason, Int>,
    val replayed: Boolean
) {
    companion object {

        /** 이미 처리한 요청이라 아무것도 하지 않은 결과를 만드는 함수. */
        fun replayed(): HandleSplitRequestResult {
            return HandleSplitRequestResult(
                newStoryId = null,
                movedArticleCount = 0,
                rejectedArticleCounts = emptyMap(),
                replayed = true
            )
        }
    }
}
