package me.rgunny.kachi.collector.config

import me.rgunny.kachi.collector.application.service.outbox.CollectorOutboxRelayPolicy
import me.rgunny.kachi.collector.domain.outbox.CollectorOutboxRetryPolicy
import org.springframework.boot.context.properties.ConfigurationProperties
import java.time.Duration

/**
 * outbox relay 실행 설정.
 */
@ConfigurationProperties(prefix = CollectorOutboxRelayProperties.PREFIX)
data class CollectorOutboxRelayProperties(
    val enabled: Boolean,
    val publisherId: String,
    val fixedDelay: Duration,
    val initialDelay: Duration,
    val batchSize: Int,
    val publishingVisibilityTimeout: Duration,
    val retry: CollectorOutboxRetryProperties
) {
    companion object {
        const val PREFIX = "kachi.collector.outbox.relay"
    }

    init {
        require(publisherId.isNotBlank()) {
            "outbox relay publisher id는 비어 있을 수 없습니다"
        }
        require(!fixedDelay.isNegative && !fixedDelay.isZero) {
            "outbox relay 실행 주기는 양수여야 합니다"
        }
        require(!initialDelay.isNegative) {
            "outbox relay 최초 실행 지연은 음수일 수 없습니다"
        }
        require(batchSize >= 1) {
            "outbox relay batch 크기는 1 이상이어야 합니다"
        }
        require(!publishingVisibilityTimeout.isNegative && !publishingVisibilityTimeout.isZero) {
            "outbox relay 발행 점유 유효 시간은 양수여야 합니다"
        }
    }

    fun toPolicy(): CollectorOutboxRelayPolicy {
        return CollectorOutboxRelayPolicy(
            batchSize = batchSize,
            publisherId = publisherId,
            retryPolicy = toRetryPolicy(),
            publishingVisibilityTimeout = publishingVisibilityTimeout
        )
    }

    fun toRetryPolicy(): CollectorOutboxRetryPolicy {
        return CollectorOutboxRetryPolicy(
            baseDelay = retry.baseDelay,
            maxDelay = retry.maxDelay,
            multiplier = retry.multiplier
        )
    }
}
