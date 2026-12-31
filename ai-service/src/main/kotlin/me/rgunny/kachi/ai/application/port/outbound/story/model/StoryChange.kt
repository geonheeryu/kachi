package me.rgunny.kachi.ai.application.port.outbound.story.model

import me.rgunny.kachi.ai.domain.story.AiStory

/**
 * 저장할 story의 전이와 그 전이를 계산한 저장 버전.
 *
 * @property expectedVersion 저장되어 있어야 하는 version(새로 여는 story면 null)
 */
data class StoryChange(
    val story: AiStory,
    val expectedVersion: Long?
)
