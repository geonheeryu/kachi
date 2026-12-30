package me.rgunny.kachi.ai.fake

import me.rgunny.kachi.ai.application.port.inbound.story.ApplyStorySplitUseCase
import me.rgunny.kachi.ai.application.port.inbound.story.model.ApplyStorySplitCommand
import me.rgunny.kachi.ai.application.port.inbound.story.model.ApplyStorySplitResult

/**
 * 받은 분리 반영 명령을 기록하고 모든 기사를 옮겨 분리 요청 [answeredRequestCount]건에 답한 결과를 돌려주는 fake.
 */
class RecordingApplyStorySplitUseCase : ApplyStorySplitUseCase {

    val commands = mutableListOf<ApplyStorySplitCommand>()
    var failure: Throwable? = null
    var answeredRequestCount: Int = 0

    override suspend fun apply(command: ApplyStorySplitCommand): ApplyStorySplitResult {
        commands += command
        failure?.let { throw it }

        return ApplyStorySplitResult(
            storyId = command.newStoryId,
            movedCount = command.newsIds.size,
            answeredRequestCount = answeredRequestCount
        )
    }
}
