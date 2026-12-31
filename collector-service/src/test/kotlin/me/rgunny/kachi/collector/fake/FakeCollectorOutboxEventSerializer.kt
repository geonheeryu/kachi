package me.rgunny.kachi.collector.fake

import me.rgunny.kachi.collector.application.port.outbound.outbox.CollectorOutboxEventSerializer
import me.rgunny.kachi.collector.application.port.outbound.outbox.model.CollectorOutboxEvent

/**
 * 직렬화 형식을 흉내 내지 않고 호출만 기록하는 serializer.
 */
class FakeCollectorOutboxEventSerializer : CollectorOutboxEventSerializer {
    val serialized: MutableList<CollectorOutboxEvent> = mutableListOf()
    var failure: RuntimeException? = null

    override fun serialize(event: CollectorOutboxEvent): String {
        failure?.let { throw it }
        serialized.add(event)

        return payloadOf(event)
    }

    companion object {
        fun payloadOf(event: CollectorOutboxEvent): String {
            return "payload:${event.type}:${event.eventKey}"
        }
    }
}
