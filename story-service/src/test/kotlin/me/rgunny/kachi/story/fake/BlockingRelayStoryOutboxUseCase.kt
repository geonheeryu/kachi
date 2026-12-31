package me.rgunny.kachi.story.fake

import kotlinx.coroutines.CompletableDeferred
import me.rgunny.kachi.story.application.port.inbound.outbox.RelayStoryOutboxUseCase
import me.rgunny.kachi.story.application.port.inbound.outbox.model.RelayStoryOutboxResult

/**
 * [release]가 완료될 때까지 실행 중 상태를 유지하는 relay 유스케이스 fake.
 */
class BlockingRelayStoryOutboxUseCase : RelayStoryOutboxUseCase {
    val started = CompletableDeferred<Unit>()
    val release = CompletableDeferred<Unit>()
    var executeCount = 0

    override suspend fun relay(): RelayStoryOutboxResult {
        executeCount += 1
        started.complete(Unit)
        release.await()

        return RecordingRelayStoryOutboxUseCase.emptyResult()
    }
}
