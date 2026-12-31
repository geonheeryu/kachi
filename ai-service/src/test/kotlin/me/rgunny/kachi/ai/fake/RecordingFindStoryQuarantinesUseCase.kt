package me.rgunny.kachi.ai.fake

import me.rgunny.kachi.ai.application.port.inbound.quarantine.FindStoryQuarantinesUseCase
import me.rgunny.kachi.ai.application.port.inbound.quarantine.model.FindStoryQuarantinesQuery
import me.rgunny.kachi.ai.application.port.inbound.quarantine.model.FindStoryQuarantinesResult

/**
 * 전달받은 조회 조건을 보관하고 [result]를 돌려주는 story 격리 조회 유스케이스 fake.
 */
class RecordingFindStoryQuarantinesUseCase : FindStoryQuarantinesUseCase {
    var lastQuery: FindStoryQuarantinesQuery? = null
    var result = FindStoryQuarantinesResult(quarantines = emptyList(), next = null)

    override suspend fun find(query: FindStoryQuarantinesQuery): FindStoryQuarantinesResult {
        lastQuery = query

        return result
    }
}
