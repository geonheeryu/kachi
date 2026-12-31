package me.rgunny.kachi.story.adapter.outbound.persistence.story

import java.time.Instant
import org.springframework.data.annotation.Id
import org.springframework.data.mongodb.core.index.Indexed
import org.springframework.data.mongodb.core.mapping.Document

/**
 * 처리한 분리 요청을 같은 요청이 다시 와도 한 번만 처리하도록 남기는 MongoDB Document.
 *
 * [RETENTION]이 요청 topic `ai.story.split-requested`의 보존 기간보다 짧으면 이미 처리한 요청이 다시 처리될 수 있다.
 */
@Document(collection = "story_split_requests")
data class StorySplitRequestMongoDocument(
    @Id
    val id: String,
    @Indexed(name = TTL_INDEX_NAME, expireAfter = RETENTION)
    val processedAt: Instant
) {

    companion object {
        const val TTL_INDEX_NAME = "ix_story_split_requests_processed_at_ttl"

        /** 처리한 요청 기록의 보존 기간(30일). */
        const val RETENTION = "30d"
    }
}
