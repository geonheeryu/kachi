package me.rgunny.kachi.ai.application.port.inbound.quarantine

import me.rgunny.kachi.ai.application.port.inbound.quarantine.model.FindStoryQuarantineDetailQuery
import me.rgunny.kachi.ai.application.port.inbound.quarantine.model.StoryQuarantineDetail

/**
 * 한 story의 가장 최근 격리를 자세히 조회하는 입력 포트.
 */
interface FindStoryQuarantineDetailUseCase {
    suspend fun find(query: FindStoryQuarantineDetailQuery): StoryQuarantineDetail
}
