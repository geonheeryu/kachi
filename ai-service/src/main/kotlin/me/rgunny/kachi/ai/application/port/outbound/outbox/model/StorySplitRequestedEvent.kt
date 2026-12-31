package me.rgunny.kachi.ai.application.port.outbound.outbox.model

import java.time.Instant
import java.util.UUID
import me.rgunny.kachi.ai.domain.outbox.AiOutboxEventType

/**
 * 요약 판정이 다른 사건으로 본 기사들의 분리를 요청하는 사건.
 *
 * [firstSeq]는 그 기사들 가운데 가장 작은 일련번호다.
 */
data class StorySplitRequestedEvent(
    val storyId: UUID,
    val firstSeq: Long,
    val newsIds: List<UUID>,
    val requestedAt: Instant,
    override val schemaVersion: Int = SCHEMA_VERSION
) : AiOutboxEvent {

    init {
        require(newsIds.isNotEmpty()) { "분리를 요청할 기사는 하나 이상이어야 합니다" }
    }

    override val type: AiOutboxEventType
        get() = AiOutboxEventType.STORY_SPLIT_REQUESTED

    /**
     * 분리 요청의 식별자(요약 이벤트와 outbox unique index 공유).
     */
    override val eventKey: String
        get() = "split:$storyId:$firstSeq"

    override val partitionKey: String
        get() = storyId.toString()

    companion object {
        const val SCHEMA_VERSION = 2
    }
}
