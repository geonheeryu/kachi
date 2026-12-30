package me.rgunny.kachi.ai.application.port.inbound.summary.model

import me.rgunny.kachi.ai.domain.story.StoryId

/**
 * story 하나를 맡아 진행한 요약의 결과.
 */
data class SummarizeDueStoryResult(
    val storyId: StoryId,
    val outcome: StorySummaryOutcome
)
