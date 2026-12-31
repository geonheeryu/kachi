package me.rgunny.kachi.ai.config

import java.time.Duration
import org.springframework.boot.context.properties.ConfigurationProperties

/**
 * story 이벤트 consumer 설정.
 *
 * [maxPollRecords]건의 처리 시간과 [Retry]의 `max-backoff`를 더해 `max.poll.interval.ms`를 넘으면 Kafka가 이 소비자의 파티션을 회수한다.
 */
@ConfigurationProperties(prefix = StoryEventConsumerProperties.PREFIX)
data class StoryEventConsumerProperties(
    val groupId: String,
    val autoOffsetReset: String,
    val concurrency: Int,
    val maxPollRecords: Int,
    val topics: Topics,
    val dlt: Dlt,
    val retry: Retry
) {
    companion object {
        const val PREFIX = "kachi.ai.consumer"
    }

    init {
        require(groupId.isNotBlank()) { "group-id는 비어 있을 수 없습니다" }
        require(autoOffsetReset.isNotBlank()) { "auto-offset-reset은 비어 있을 수 없습니다" }
        require(concurrency >= 1) { "concurrency는 1 이상이어야 합니다: $concurrency" }
        require(maxPollRecords >= 1) { "max-poll-records는 1 이상이어야 합니다: $maxPollRecords" }
    }

    data class Topics(
        val storyArticleAttached: String,
        val storyMerged: String,
        val storySplit: String,
        val storySplitRejected: String
    ) {
        init {
            require(storyArticleAttached.isNotBlank()) { "story-article-attached topic은 비어 있을 수 없습니다" }
            require(storyMerged.isNotBlank()) { "story-merged topic은 비어 있을 수 없습니다" }
            require(storySplit.isNotBlank()) { "story-split topic은 비어 있을 수 없습니다" }
            require(storySplitRejected.isNotBlank()) { "story-split-rejected topic은 비어 있을 수 없습니다" }
        }

        /** 이 consumer가 읽는 topic 전부. */
        val all: Set<String>
            get() = setOf(storyArticleAttached, storyMerged, storySplit, storySplitRejected)
    }

    data class Dlt(
        val topic: String
    ) {
        init {
            require(topic.isNotBlank()) { "dlt topic은 비어 있을 수 없습니다" }
        }
    }

    data class Retry(
        val initialBackoff: Duration,
        val maxBackoff: Duration,
        val multiplier: Double
    ) {
        init {
            require(!initialBackoff.isNegative && !initialBackoff.isZero) { "retry.initial-backoff는 0보다 커야 합니다" }
            require(maxBackoff >= initialBackoff) { "retry.max-backoff는 initial-backoff 이상이어야 합니다" }
            require(multiplier >= 1.0) { "retry.multiplier는 1 이상이어야 합니다: $multiplier" }
        }
    }
}
