package me.rgunny.kachi.story.application.port.inbound.split

import me.rgunny.kachi.story.application.port.inbound.split.model.HandleSplitRequestCommand
import me.rgunny.kachi.story.application.port.inbound.split.model.HandleSplitRequestResult

/**
 * 분리 요청 하나를 판정해 나누거나 거절하는 유스케이스.
 */
interface HandleSplitRequestUseCase {

    suspend fun handle(command: HandleSplitRequestCommand): HandleSplitRequestResult
}
