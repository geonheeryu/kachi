package me.rgunny.kachi.collector.application.service.outbox

import me.rgunny.kachi.collector.domain.outbox.CollectorOutboxRetryPolicy
import java.time.Duration

/**
 * relay tick 한 번이 지키는 정책.
 *
 * [batchSize]건을 차례로 발행하는 시간이 [publishingVisibilityTimeout]보다 길면 다른 인스턴스가 발행 중인 행을 회수해 같은 행이 두 번 발행될 수 있다.
 */
data class CollectorOutboxRelayPolicy(
    val batchSize: Int,
    val publisherId: String,
    val retryPolicy: CollectorOutboxRetryPolicy,
    val publishingVisibilityTimeout: Duration
)
