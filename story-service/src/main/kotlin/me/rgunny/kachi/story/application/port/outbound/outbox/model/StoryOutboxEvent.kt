package me.rgunny.kachi.story.application.port.outbound.outbox.model

import java.time.Instant
import me.rgunny.kachi.story.domain.outbox.StoryOutbox
import me.rgunny.kachi.story.domain.outbox.StoryOutboxEventType

/**
 * 발행 대상 story 이벤트.
 */
sealed interface StoryOutboxEvent {
    val schemaVersion: Int
    val type: StoryOutboxEventType

    /** 같은 이벤트를 두 번 기록하지 않게 막는 outbox unique index의 값. */
    val eventKey: String

    /** 발행 순서를 지켜야 하는 단위인 story의 식별자. */
    val partitionKey: String
}

/** 이벤트와 직렬화한 [payload]로 발행 대기 행을 만드는 함수. */
fun StoryOutboxEvent.toOutbox(payload: String, now: Instant): StoryOutbox {
    return StoryOutbox.create(
        eventType = type,
        eventKey = eventKey,
        partitionKey = partitionKey,
        payload = payload,
        now = now
    )
}
