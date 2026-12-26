package me.rgunny.kachi.story.application.port.inbound.outbox

import me.rgunny.kachi.story.application.port.inbound.outbox.model.StoryOutboxBacklog

/**
 * outbox에서 발행되지 못하고 남은 행의 밀림을 측정하는 유스케이스.
 */
interface MeasureStoryOutboxBacklogUseCase {

    suspend fun measure(): StoryOutboxBacklog
}
