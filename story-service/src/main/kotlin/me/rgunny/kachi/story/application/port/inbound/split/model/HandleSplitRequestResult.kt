package me.rgunny.kachi.story.application.port.inbound.split.model

import me.rgunny.kachi.story.domain.SplitRejectionReason
import me.rgunny.kachi.story.domain.StoryId

/**
 * 분리 요청 하나를 처리한 결과.
 *
 * [newStoryId]는 기사를 옮긴 새 story이고, 옮긴 기사가 없으면 null이다.
 * [rejectedArticleCounts]는 사유별 거절 기사 수이고 0인 사유는 갖지 않는다.
 * [replayed]가 true면 이미 처리한 요청이라 아무것도 쓰지 않았고, [newStoryId]는 null, [movedArticleCount]는 0, [rejectedArticleCounts]는 비어 있다.
 */
data class HandleSplitRequestResult(
    val newStoryId: StoryId?,
    val movedArticleCount: Int,
    val rejectedArticleCounts: Map<SplitRejectionReason, Int>,
    val replayed: Boolean
) {
    companion object {

        /** 이미 처리한 요청의 결과. */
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
