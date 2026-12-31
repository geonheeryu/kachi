package me.rgunny.kachi.ai.fake

import me.rgunny.kachi.ai.application.port.inbound.outbox.RelayAiOutboxUseCase
import me.rgunny.kachi.ai.application.port.inbound.outbox.model.RelayAiOutboxResult

/**
 * 항상 실패하는 relay 유스케이스 fake.
 */
class FailingRelayAiOutboxUseCase : RelayAiOutboxUseCase {
    var invokeCount = 0

    override suspend fun relay(): RelayAiOutboxResult {
        invokeCount += 1
        throw IllegalStateException("outbox relay failed")
    }
}
