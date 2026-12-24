package me.rgunny.kachi.notification.application.service

import java.time.Duration
import me.rgunny.kachi.notification.domain.retry.ExponentialBackoffPolicy

/**
 * 멈춘 알림의 재발행 간격과 기한, 한 주기의 상한.
 */
data class RepublishStalledNotificationPolicy(
    val dispatchTopic: String,
    /**
     * 재발행 횟수에 따라 늘어나는 간격.
     */
    val backoff: ExponentialBackoffPolicy,
    /**
     * 접수 시각부터 재발행을 멈추고 끝낼 때까지의 시간.
     *
     * worker의 `idempotency-key-ttl`보다 짧아야 한다.
     * 길면 이미 나간 알림이 가드가 풀린 뒤 다시 발송된다(ADR 050).
     */
    val expiresAfter: Duration,
    /**
     * 한 주기에 상태를 바꿀 알림 수의 상한.
     */
    val batchSize: Int,
    /**
     * 한 주기에 조회할 알림 수의 상한.
     */
    val scanLimit: Int,
) {
    init {
        require(dispatchTopic.isNotBlank()) { "dispatchTopic must not be blank" }
        require(expiresAfter > backoff.baseDelay) { "expiresAfter must be longer than the first republish delay" }
        require(batchSize > 0) { "batchSize must be positive" }
        require(scanLimit >= batchSize) { "scanLimit must not be less than batchSize" }
    }
}
