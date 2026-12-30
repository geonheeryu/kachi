package me.rgunny.kachi.ai.application.port.inbound.quarantine.model

import me.rgunny.kachi.ai.domain.story.StoryId

/**
 * 한 story의 가장 최근 격리를 자세히 읽는 조회 조건.
 */
data class FindStoryQuarantineDetailQuery(
    val storyId: StoryId
)
