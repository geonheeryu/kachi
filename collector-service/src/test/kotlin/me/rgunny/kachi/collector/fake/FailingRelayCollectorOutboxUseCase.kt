package me.rgunny.kachi.collector.fake

import me.rgunny.kachi.collector.application.port.inbound.outbox.RelayCollectorOutboxUseCase
import me.rgunny.kachi.collector.application.port.inbound.outbox.model.RelayCollectorOutboxResult

/**
 * 항상 실패하는 relay 유스케이스 fake.
 */
class FailingRelayCollectorOutboxUseCase : RelayCollectorOutboxUseCase {
    var invokeCount = 0

    override suspend fun relay(): RelayCollectorOutboxResult {
        invokeCount += 1
        throw IllegalStateException("outbox relay failed")
    }
}
