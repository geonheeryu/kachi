package me.rgunny.kachi.ai.application.service.outbox

import me.rgunny.kachi.ai.domain.outbox.AiOutboxRetryPolicy
import java.time.Duration

/**
 * relay tick 한 번이 지키는 정책.
 *
 * producer가 전송을 끝내는 시간이 [publishingVisibilityTimeout]보다 길면 같은 행이 두 번 발행될 수 있다.
 */
data class AiOutboxRelayPolicy(
    val batchSize: Int,
    val publisherId: String,
    val retryPolicy: AiOutboxRetryPolicy,
    val publishingVisibilityTimeout: Duration
)
