package me.rgunny.kachi.ai.application.port.inbound.backlog

import me.rgunny.kachi.ai.application.port.inbound.backlog.model.StoryBacklog

/**
 * 요약을 기다리는 story와 격리된 story를 측정하는 유스케이스.
 */
interface MeasureStoryBacklogUseCase {

    suspend fun measure(): StoryBacklog
}
