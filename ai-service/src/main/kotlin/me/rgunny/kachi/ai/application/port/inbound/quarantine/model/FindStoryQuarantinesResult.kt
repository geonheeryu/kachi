package me.rgunny.kachi.ai.application.port.inbound.quarantine.model

import me.rgunny.kachi.ai.application.port.outbound.quarantine.model.StoryQuarantineCursor

/**
 * story 격리 기록 한 페이지.
 *
 * @property next 다음 페이지를 읽을 위치(마지막 페이지면 null)
 */
data class FindStoryQuarantinesResult(
    val quarantines: List<StoryQuarantineSnapshot>,
    val next: StoryQuarantineCursor?
)
