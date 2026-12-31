package me.rgunny.kachi.collector.fake

import me.rgunny.kachi.collector.application.exception.CollectorException
import me.rgunny.kachi.collector.application.port.inbound.outbox.RecoverCollectorOutboxUseCase
import me.rgunny.kachi.collector.application.port.inbound.outbox.model.CollectorOutboxSummary
import me.rgunny.kachi.collector.application.port.inbound.outbox.model.RecoverCollectorOutboxCommand
import me.rgunny.kachi.collector.application.port.inbound.outbox.model.RecoverCollectorOutboxResult
import me.rgunny.kachi.collector.domain.outbox.CollectorOutboxStatus
import me.rgunny.kachi.collector.fixture.CollectorTestFixture

/**
 * 전달받은 command를 그대로 보관하는 outbox 복구 유스케이스 fake.
 */
class RecordingRecoverCollectorOutboxUseCase : RecoverCollectorOutboxUseCase {
    var invokeCount = 0
    var lastCommand: RecoverCollectorOutboxCommand? = null
    var failure: CollectorException? = null

    override suspend fun recover(command: RecoverCollectorOutboxCommand): RecoverCollectorOutboxResult {
        invokeCount += 1
        lastCommand = command
        failure?.let { throw it }

        val recovered = CollectorTestFixture.restoredOutbox(
            id = command.outboxId,
            status = CollectorOutboxStatus.DEAD,
            retryCount = 5,
            lastError = "broker down"
        ).recoverToPending(CollectorTestFixture.NOW)

        return RecoverCollectorOutboxResult(
            outbox = CollectorOutboxSummary.from(recovered),
            recoveredAt = CollectorTestFixture.NOW
        )
    }
}
