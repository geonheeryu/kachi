package me.rgunny.kachi.story.config

import java.time.Duration
import org.springframework.boot.context.properties.ConfigurationProperties

/**
 * 기사 이벤트와 분리 요청 consumer의 설정.
 *
 * [maxPollRecords]건의 처리 시간과 [Retry]의 `max-backoff`를 더해 `max.poll.interval.ms`를 넘으면 Kafka가 이 소비자의 파티션을 회수한다.
 */
@ConfigurationProperties(prefix = StoryConsumerProperties.PREFIX)
data class StoryConsumerProperties(
    val groupId: String,
    val autoOffsetReset: String,
    val concurrency: Int,
    val maxPollRecords: Int,
    val topics: Topics,
    val dlt: Dlt,
    val retry: Retry,
    val splitRequest: SplitRequest
) {
    companion object {
        const val PREFIX = "kachi.story.consumer"
    }

    init {
        require(groupId.isNotBlank()) { "group-id는 비어 있을 수 없습니다" }
        require(autoOffsetReset.isNotBlank()) { "auto-offset-reset은 비어 있을 수 없습니다" }
        require(concurrency >= 1) { "concurrency는 1 이상이어야 합니다: $concurrency" }
        require(maxPollRecords >= 1) { "max-poll-records는 1 이상이어야 합니다: $maxPollRecords" }
    }

    data class Topics(
        val newsCollected: String
    ) {
        init {
            require(newsCollected.isNotBlank()) { "news-collected topic은 비어 있을 수 없습니다" }
        }
    }

    data class Dlt(
        val topic: String
    ) {
        init {
            require(topic.isNotBlank()) { "dlt topic은 비어 있을 수 없습니다" }
        }
    }

    data class SplitRequest(
        val enabled: Boolean,
        val groupId: String,
        val topic: String,
        val dlt: Dlt
    ) {
        init {
            require(groupId.isNotBlank()) { "split-request group-id는 비어 있을 수 없습니다" }
            require(topic.isNotBlank()) { "split-request topic은 비어 있을 수 없습니다" }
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
