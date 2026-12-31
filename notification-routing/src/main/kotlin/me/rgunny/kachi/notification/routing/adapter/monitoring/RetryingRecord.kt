package me.rgunny.kachi.notification.routing.adapter.monitoring

import java.time.Instant
import org.apache.kafka.clients.consumer.Consumer

/**
 * 파티션에서 재시도 중인 레코드의 위치와 처음 실패한 시각([revokedFrom]은 이 파티션을 내놓고 새 배정을 아직 받지 않은 소비자이며 없으면 null).
 */
internal data class RetryingRecord(
    val offset: Long,
    val firstFailedAt: Instant,
    val revokedFrom: Consumer<*, *>? = null,
)
