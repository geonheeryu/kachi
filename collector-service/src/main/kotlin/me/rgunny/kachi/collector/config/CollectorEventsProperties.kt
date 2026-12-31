package me.rgunny.kachi.collector.config

import me.rgunny.kachi.collector.domain.outbox.CollectorOutboxEventType
import org.springframework.boot.context.properties.ConfigurationProperties
import java.time.Duration

/**
 * outbox 이벤트를 Kafka topic으로 발행하는 설정.
 */
@ConfigurationProperties(prefix = CollectorEventsProperties.PREFIX)
data class CollectorEventsProperties(
    val enabled: Boolean,
    val topics: Topics,
    val retention: Duration
) {
    init {
        require(!retention.isNegative && !retention.isZero) { "retention은 0보다 커야 합니다" }
    }

    companion object {
        const val PREFIX = "kachi.collector.events"
    }

    data class Topics(
        val newsCollected: String
    ) {
        init {
            require(newsCollected.isNotBlank()) { "news-collected topic은 비어 있을 수 없습니다" }
        }
    }

    fun topicOf(eventType: CollectorOutboxEventType): String {
        return when (eventType) {
            CollectorOutboxEventType.NEWS_COLLECTED -> topics.newsCollected
        }
    }
}
