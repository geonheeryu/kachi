package me.rgunny.kachi.story.adapter.outbound.persistence.story

import java.time.Instant
import org.springframework.data.annotation.Id
import org.springframework.data.mongodb.core.index.Indexed
import org.springframework.data.mongodb.core.mapping.Document

/**
 * `story_split_requests` 컬렉션 문서.
 *
 * `_id`는 처리한 분리 요청의 requestId라 같은 요청은 한 번만 들어간다.
 * [processedAt]에서 [RETENTION]이 지난 문서는 TTL index가 지운다.
 * [RETENTION]은 요청 topic `ai.story.split-requested`의 retention 이상이어야 한다.
 * 그 topic은 retention 설정이 없어 broker 기본값(Kafka 기본 7일)을 따른다.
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
