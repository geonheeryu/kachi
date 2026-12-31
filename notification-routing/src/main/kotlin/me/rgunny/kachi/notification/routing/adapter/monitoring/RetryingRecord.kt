package me.rgunny.kachi.notification.routing.adapter.monitoring

import java.time.Instant
import org.apache.kafka.clients.consumer.Consumer

/**
 * 파티션에서 재시도 중인 레코드의 위치와 처음 실패한 시각.
 *
 * [revokedFrom]은 리밸런스에서 이 파티션을 내놓고 아직 새 배정을 받지 않은 소비자이고, 없으면 null이다.
 */
internal data class RetryingRecord(
    val offset: Long,
    val firstFailedAt: Instant,
    val revokedFrom: Consumer<*, *>? = null,
)
