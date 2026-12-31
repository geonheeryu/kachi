package me.rgunny.kachi.ai.application.port.inbound.story.model

import java.time.Instant
import me.rgunny.kachi.ai.domain.story.StoryId
import me.rgunny.kachi.ai.domain.story.StorySnapshot

/**
 * story 병합 사실을 사본 상태에 반영하라는 명령.
 */
data class ApplyStoryMergeCommand(
    val storyId: StoryId,
    val mergedStoryId: StoryId,
    val snapshot: StorySnapshot,
    val mergedAt: Instant
) {
    init {
        require(storyId != mergedStoryId) { "story는 자신에게 흡수될 수 없습니다: ${storyId.value}" }
    }
}
