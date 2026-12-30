package me.rgunny.kachi.ai.application.service.summary

import me.rgunny.kachi.ai.domain.story.AiStory

/**
 * 저장된 [story]에서 이어서 진행할 수 있는 결과.
 */
data class SummaryContinued(
    val story: AiStory
) : SummaryProgress
