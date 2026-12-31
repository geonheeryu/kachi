package me.rgunny.kachi.ai.application.port.inbound.outbox.model

import me.rgunny.kachi.ai.domain.outbox.AiOutboxStatus

/**
 * outbox 조회 조건.
 */
data class FindAiOutboxesQuery(
    val status: AiOutboxStatus = DEFAULT_STATUS,
    val limit: Int = DEFAULT_LIMIT
) {
    init {
        require(limit in 1..MAX_LIMIT) { "outbox 조회 limit은 1 이상 $MAX_LIMIT 이하여야 합니다" }
    }

    companion object {
        val DEFAULT_STATUS: AiOutboxStatus = AiOutboxStatus.DEAD
        const val DEFAULT_LIMIT = 50
        const val MAX_LIMIT = 500
    }
}
