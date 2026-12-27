package me.rgunny.kachi.collector.fake

import me.rgunny.kachi.collector.application.port.inbound.collection.CollectNewsUseCase
import me.rgunny.kachi.collector.application.port.inbound.collection.model.CollectNewsCommand
import me.rgunny.kachi.collector.application.port.inbound.collection.model.CollectionRunResult

/**
 * 호출마다 [answer]의 결과를 돌려주거나 [answer]가 던진 예외를 그대로 던지는 수집 유스케이스.
 */
class FakeCollectNewsUseCase(
    private val answer: suspend () -> CollectionRunResult
) : CollectNewsUseCase {

    var callCount: Int = 0
        private set

    override suspend fun collect(command: CollectNewsCommand): CollectionRunResult {
        callCount += 1
        return answer()
    }
}
