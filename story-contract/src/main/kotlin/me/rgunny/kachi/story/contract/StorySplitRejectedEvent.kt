package me.rgunny.kachi.story.contract

import java.time.Instant

/**
 * story-service가 분리 요청의 기사를 한 사유로 거절했음을 알릴 때 사용하는 이벤트 계약.
 */
data class StorySplitRejectedEvent(
    val schemaVersion: Int = CURRENT_SCHEMA_VERSION,
    val requestId: String,
    val storyId: String,
    val newsIds: List<String>,
    val reason: StorySplitRejectionReason,
    val rejectedAt: Instant
) {
    companion object {
        const val CURRENT_SCHEMA_VERSION = 1
    }
}
