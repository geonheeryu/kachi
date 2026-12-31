package me.rgunny.kachi.story.fake

import me.rgunny.kachi.story.application.port.inbound.outbox.RelayStoryOutboxUseCase
import me.rgunny.kachi.story.application.port.inbound.outbox.model.RelayStoryOutboxResult

/**
 * 항상 실패하는 relay 유스케이스 fake.
 */
class FailingRelayStoryOutboxUseCase : RelayStoryOutboxUseCase {
    var invokeCount = 0

    override suspend fun relay(): RelayStoryOutboxResult {
        invokeCount += 1
        throw IllegalStateException("outbox relay failed")
    }
}
