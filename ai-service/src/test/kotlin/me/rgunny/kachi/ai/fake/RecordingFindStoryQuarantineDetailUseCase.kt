package me.rgunny.kachi.ai.fake

import me.rgunny.kachi.ai.application.exception.StoryQuarantineNotFoundException
import me.rgunny.kachi.ai.application.port.inbound.quarantine.FindStoryQuarantineDetailUseCase
import me.rgunny.kachi.ai.application.port.inbound.quarantine.model.FindStoryQuarantineDetailQuery
import me.rgunny.kachi.ai.application.port.inbound.quarantine.model.StoryQuarantineDetail

/**
 * [detail]을 돌려주고, 없으면 기록이 없는 실패를 던지는 story 격리 상세 조회 유스케이스 fake.
 */
class RecordingFindStoryQuarantineDetailUseCase : FindStoryQuarantineDetailUseCase {
    var detail: StoryQuarantineDetail? = null

    override suspend fun find(query: FindStoryQuarantineDetailQuery): StoryQuarantineDetail {
        return detail ?: throw StoryQuarantineNotFoundException(query.storyId)
    }
}
