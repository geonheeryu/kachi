package me.rgunny.kachi.story.config

import java.time.Duration
import org.springframework.boot.context.properties.ConfigurationProperties

/**
 * outbox 이벤트를 Kafka topic으로 발행하는 설정.
 */
@ConfigurationProperties(prefix = StoryEventsProperties.PREFIX)
data class StoryEventsProperties(
    val enabled: Boolean,
    val topics: Topics,
    val retention: Duration
) {
    companion object {
        const val PREFIX = "kachi.story.events"
    }

    init {
        require(!retention.isNegative && !retention.isZero) { "events retention은 양수여야 합니다: $retention" }
    }

    data class Topics(
        val articleAttached: String,
        val merged: String,
        val split: String,
        val splitRejected: String
    ) {
        init {
            require(articleAttached.isNotBlank()) { "article-attached topic은 비어 있을 수 없습니다" }
            require(merged.isNotBlank()) { "merged topic은 비어 있을 수 없습니다" }
            require(split.isNotBlank()) { "split topic은 비어 있을 수 없습니다" }
            require(splitRejected.isNotBlank()) { "split-rejected topic은 비어 있을 수 없습니다" }
        }
    }
}
