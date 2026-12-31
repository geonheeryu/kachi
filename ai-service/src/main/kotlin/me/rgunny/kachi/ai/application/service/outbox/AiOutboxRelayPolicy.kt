package me.rgunny.kachi.ai.application.service.outbox

import me.rgunny.kachi.ai.domain.outbox.AiOutboxRetryPolicy
import java.time.Duration

/**
 * relay tick 한 번이 지키는 정책.
 */
data class AiOutboxRelayPolicy(
    val batchSize: Int,
    val publisherId: String,
    val retryPolicy: AiOutboxRetryPolicy,
    val publishingVisibilityTimeout: Duration
)
