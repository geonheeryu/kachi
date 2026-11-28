package me.rgunny.kachi.story.fake

import me.rgunny.kachi.story.application.port.inbound.split.HandleSplitRequestUseCase
import me.rgunny.kachi.story.application.port.inbound.split.model.HandleSplitRequestCommand
import me.rgunny.kachi.story.application.port.inbound.split.model.HandleSplitRequestResult

/**
 * 분리 요청 명령을 기록하고 정해 둔 결과나 실패를 돌려주는 분리 요청 유스케이스.
 */
class RecordingHandleSplitRequestUseCase : HandleSplitRequestUseCase {
    var result: HandleSplitRequestResult? = null
    var failure: Throwable? = null
    val commands: MutableList<HandleSplitRequestCommand> = mutableListOf()

    override suspend fun handle(command: HandleSplitRequestCommand): HandleSplitRequestResult {
        commands += command
        failure?.let { throw it }

        return requireNotNull(result) { "돌려줄 결과를 지정하지 않았습니다" }
    }
}
