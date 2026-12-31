package me.rgunny.kachi.ai.application.port.outbound.outbox.model

import me.rgunny.kachi.ai.domain.outbox.AiOutbox
import me.rgunny.kachi.ai.domain.outbox.AiOutboxEventType
import java.time.Instant

/**
 * outbox에 기록해 발행할 도메인 이벤트.
 */
sealed interface AiOutboxEvent {
    val schemaVersion: Int
    val type: AiOutboxEventType

    /** 같은 이벤트를 두 번 기록하지 않게 막는 outbox unique index의 값. */
    val eventKey: String

    /** 발행 순서를 지켜야 하는 단위의 식별자. */
    val partitionKey: String
}

/**
 * 이벤트와 직렬화한 [payload]로 발행 대기 행을 만드는 함수.
 */
fun AiOutboxEvent.toOutbox(payload: String, now: Instant): AiOutbox {
    return AiOutbox.create(
        eventType = type,
        eventKey = eventKey,
        partitionKey = partitionKey,
        payload = payload,
        now = now
    )
}
