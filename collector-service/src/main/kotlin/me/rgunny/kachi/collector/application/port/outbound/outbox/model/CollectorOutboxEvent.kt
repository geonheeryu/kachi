package me.rgunny.kachi.collector.application.port.outbound.outbox.model

import me.rgunny.kachi.collector.domain.outbox.CollectorOutbox
import me.rgunny.kachi.collector.domain.outbox.CollectorOutboxEventType
import java.time.Instant

/**
 * 발행 대상 도메인 이벤트.
 */
sealed interface CollectorOutboxEvent {
    val schemaVersion: Int
    val type: CollectorOutboxEventType

    /** 같은 이벤트를 두 번 기록하지 않게 막는 outbox unique index의 값. */
    val eventKey: String

    /** 발행 순서를 지켜야 하는 단위의 식별자. */
    val partitionKey: String

    companion object {
        const val CURRENT_SCHEMA_VERSION = 1
    }
}

/**
 * 이벤트와 직렬화한 [payload]로 발행 대기 행을 만드는 함수.
 */
fun CollectorOutboxEvent.toOutbox(payload: String, now: Instant): CollectorOutbox {
    return CollectorOutbox.create(
        eventType = type,
        eventKey = eventKey,
        partitionKey = partitionKey,
        payload = payload,
        now = now
    )
}
