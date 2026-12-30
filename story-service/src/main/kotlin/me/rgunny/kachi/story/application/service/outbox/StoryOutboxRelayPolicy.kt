package me.rgunny.kachi.story.application.service.outbox

import java.time.Duration
import me.rgunny.kachi.story.domain.outbox.StoryOutboxRetryPolicy

/**
 * relay tick 한 번이 지키는 정책.
 *
 * [publishingVisibilityTimeout]은 발행 중인 행을 죽은 것으로 보기까지 기다리는 시간이다.
 * 행 하나의 발행이 이 시간보다 오래 걸리면 다른 인스턴스가 발행 중인 행을 회수하므로 producer의 timeout은 이 값보다 짧아야 한다.
 */
data class StoryOutboxRelayPolicy(
    val batchSize: Int,
    val publisherId: String,
    val retryPolicy: StoryOutboxRetryPolicy,
    val publishingVisibilityTimeout: Duration
)
