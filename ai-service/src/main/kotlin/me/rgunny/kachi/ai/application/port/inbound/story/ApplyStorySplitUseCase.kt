package me.rgunny.kachi.ai.application.port.inbound.story

import me.rgunny.kachi.ai.application.port.inbound.story.model.ApplyStorySplitCommand
import me.rgunny.kachi.ai.application.port.inbound.story.model.ApplyStorySplitResult

/**
 * story 분리 이벤트를 받아 떼어 낸 기사를 새 story로 옮기는 유스케이스.
 */
interface ApplyStorySplitUseCase {
    suspend fun apply(command: ApplyStorySplitCommand): ApplyStorySplitResult
}
