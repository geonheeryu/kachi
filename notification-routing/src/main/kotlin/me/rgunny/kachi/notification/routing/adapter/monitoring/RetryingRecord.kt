package me.rgunny.kachi.notification.routing.adapter.monitoring

import java.time.Instant

/**
 * 파티션에서 재시도 중인 레코드의 위치와 처음 실패한 시각.
 */
internal data class RetryingRecord(
    val offset: Long,
    val firstFailedAt: Instant,
)
