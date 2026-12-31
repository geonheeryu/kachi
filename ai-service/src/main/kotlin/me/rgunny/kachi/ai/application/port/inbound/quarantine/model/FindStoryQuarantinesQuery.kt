package me.rgunny.kachi.ai.application.port.inbound.quarantine.model

import me.rgunny.kachi.ai.application.port.outbound.quarantine.model.StoryQuarantineCursor
import me.rgunny.kachi.ai.domain.quarantine.StoryQuarantineStatus

/**
 * story 격리 기록의 조회 조건.
 *
 * @property after 앞 페이지의 [FindStoryQuarantinesResult.next](첫 페이지면 null)
 */
data class FindStoryQuarantinesQuery(
    val status: StoryQuarantineStatus,
    val after: StoryQuarantineCursor?,
    val size: Int
) {
    init {
        require(size in 1..MAX_SIZE) { "조회 개수는 1 이상 $MAX_SIZE 이하여야 합니다: $size" }
    }

    companion object {
        const val MAX_SIZE = 100
    }
}
