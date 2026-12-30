package me.rgunny.kachi.story.application.service.outbox

import java.time.Duration
import me.rgunny.kachi.story.domain.outbox.StoryOutboxRetryPolicy

/**
 * relay tick 한 번이 지키는 정책.
 *
 * [publishingVisibilityTimeout]은 발행 중인 행을 죽은 것으로 보기까지 기다리는 시간이다.
 * 한 tick이 이 시간보다 오래 걸리면 자기가 잡고 있는 행을 다음 tick이 회수한다.
 * 종류마다 실패 하나에서 멈추므로 `이벤트 종류의 수 x 발행 1건 timeout`이 이 값을 넘지 않아야 한다.
 */
data class StoryOutboxRelayPolicy(
    val batchSize: Int,
    val publisherId: String,
    val retryPolicy: StoryOutboxRetryPolicy,
    val publishingVisibilityTimeout: Duration
)
