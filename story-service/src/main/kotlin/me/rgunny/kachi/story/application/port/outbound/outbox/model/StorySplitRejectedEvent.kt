package me.rgunny.kachi.story.application.port.outbound.outbox.model

import java.time.Instant
import java.util.UUID
import me.rgunny.kachi.story.domain.SplitRejectionReason
import me.rgunny.kachi.story.domain.outbox.StoryOutboxEventType

/**
 * 분리 요청이 거절된 사건.
 */
data class StorySplitRejectedEvent(
    val requestId: String,
    val storyId: UUID,
    val newsIds: List<UUID>,
    val reason: SplitRejectionReason,
    val rejectedAt: Instant,
    override val schemaVersion: Int = SCHEMA_VERSION
) : StoryOutboxEvent {

    init {
        require(requestId.isNotBlank()) { "requestId는 비어 있을 수 없습니다" }
    }

    override val type: StoryOutboxEventType
        get() = StoryOutboxEventType.SPLIT_REJECTED

    override val eventKey: String
        get() = "split-rejected:$requestId:$reason"

    override val partitionKey: String
        get() = storyId.toString()

    companion object {
        const val SCHEMA_VERSION = 1
    }
}
