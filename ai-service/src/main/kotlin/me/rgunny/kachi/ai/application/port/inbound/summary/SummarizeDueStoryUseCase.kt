package me.rgunny.kachi.ai.application.port.inbound.summary

import me.rgunny.kachi.ai.application.port.inbound.summary.model.SummarizeDueStoryResult

/**
 * 요약할 시각이 된 story 하나를 맡아 요약을 진행하는 입력 포트.
 */
interface SummarizeDueStoryUseCase {

    /**
     * 요약할 시각이 가장 이른 story를 맡아 라운드를 진행하는 함수(맡을 story가 없으면 null).
     */
    suspend fun summarizeNext(): SummarizeDueStoryResult?
}
