package me.rgunny.kachi.collector.fake

import me.rgunny.kachi.collector.application.port.outbound.outbox.CollectorOutboxPublisherPort
import me.rgunny.kachi.collector.domain.outbox.CollectorOutbox

/**
 * 발행 시도를 기록하고 지정한 예외를 던지는 fake(실패한 시도도 [published]에 남음).
 */
class FakeCollectorOutboxPublisherPort : CollectorOutboxPublisherPort {
    val published: MutableList<CollectorOutbox> = mutableListOf()
    var failure: Throwable? = null

    /** 발행을 시도할 때마다 부르는 동작. */
    var onPublish: () -> Unit = {}

    override suspend fun publish(outbox: CollectorOutbox) {
        published.add(outbox)
        onPublish()

        failure?.let { throw it }
    }
}
