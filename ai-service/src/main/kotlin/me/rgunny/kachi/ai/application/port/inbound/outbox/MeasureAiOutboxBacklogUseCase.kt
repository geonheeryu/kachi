package me.rgunny.kachi.ai.application.port.inbound.outbox

import me.rgunny.kachi.ai.application.port.inbound.outbox.model.AiOutboxBacklog

/**
 * outbox에서 발행되지 못하고 남은 행의 밀림을 측정하는 유스케이스.
 */
interface MeasureAiOutboxBacklogUseCase {

    suspend fun measure(): AiOutboxBacklog
}
