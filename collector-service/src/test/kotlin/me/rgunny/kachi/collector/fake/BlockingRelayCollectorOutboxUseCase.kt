package me.rgunny.kachi.collector.fake

import kotlinx.coroutines.CompletableDeferred
import me.rgunny.kachi.collector.application.port.inbound.outbox.RelayCollectorOutboxUseCase
import me.rgunny.kachi.collector.application.port.inbound.outbox.model.RelayCollectorOutboxResult

/**
 * [release]가 완료될 때까지 실행 중 상태를 유지하는 relay 유스케이스 fake.
 */
class BlockingRelayCollectorOutboxUseCase : RelayCollectorOutboxUseCase {
    val started = CompletableDeferred<Unit>()
    val release = CompletableDeferred<Unit>()
    var executeCount = 0

    override suspend fun relay(): RelayCollectorOutboxResult {
        executeCount += 1
        started.complete(Unit)
        release.await()

        return RecordingRelayCollectorOutboxUseCase.emptyResult()
    }
}
