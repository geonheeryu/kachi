package me.rgunny.kachi.ai.application.port.inbound.story

import me.rgunny.kachi.ai.application.port.inbound.story.model.RejectStorySplitCommand
import me.rgunny.kachi.ai.application.port.inbound.story.model.RejectStorySplitResult

/**
 * 분리 요청의 거절을 받아 응답을 기다리던 기사를 요약 대상으로 되돌리는 유스케이스.
 */
interface RejectStorySplitUseCase {
    suspend fun reject(command: RejectStorySplitCommand): RejectStorySplitResult
}
