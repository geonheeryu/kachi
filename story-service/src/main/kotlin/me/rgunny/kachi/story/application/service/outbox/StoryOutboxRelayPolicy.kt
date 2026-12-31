package me.rgunny.kachi.story.application.service.outbox

import java.time.Duration
import me.rgunny.kachi.story.domain.outbox.StoryOutboxRetryPolicy

/**
 * relay tick 한 번이 지키는 정책.
 *
 * producer가 전송을 끝내는 시간이 [publishingVisibilityTimeout]보다 길면 같은 행이 두 번 발행될 수 있다.
 */
data class StoryOutboxRelayPolicy(
    val batchSize: Int,
    val publisherId: String,
    val retryPolicy: StoryOutboxRetryPolicy,
    val publishingVisibilityTimeout: Duration
)
