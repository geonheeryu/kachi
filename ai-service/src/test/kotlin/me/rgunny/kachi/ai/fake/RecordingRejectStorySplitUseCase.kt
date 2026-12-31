package me.rgunny.kachi.ai.fake

import me.rgunny.kachi.ai.application.port.inbound.story.RejectStorySplitUseCase
import me.rgunny.kachi.ai.application.port.inbound.story.model.RejectStorySplitCommand
import me.rgunny.kachi.ai.application.port.inbound.story.model.RejectStorySplitResult

/**
 * 받은 분리 거절 명령을 기록하고 돌아온 기사 수 [returnedCount]를 돌려주는 fake.
 */
class RecordingRejectStorySplitUseCase : RejectStorySplitUseCase {

    val commands = mutableListOf<RejectStorySplitCommand>()
    var failure: Throwable? = null
    var returnedCount: Int? = null

    override suspend fun reject(command: RejectStorySplitCommand): RejectStorySplitResult {
        commands += command
        failure?.let { throw it }

        return RejectStorySplitResult(returnedCount = returnedCount ?: command.newsIds.size)
    }
}
