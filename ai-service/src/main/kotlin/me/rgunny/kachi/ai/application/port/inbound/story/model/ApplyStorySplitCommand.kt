package me.rgunny.kachi.ai.application.port.inbound.story.model

import java.time.Instant
import java.util.UUID
import me.rgunny.kachi.ai.domain.story.StoryId
import me.rgunny.kachi.ai.domain.story.StorySnapshot

/**
 * story 분리 사실을 사본 상태에 반영하라는 명령.
 *
 * [storyId]가 원 story, [newStoryId]가 [newsIds]의 기사로 연 story다.
 * [snapshot]과 [newSnapshot]은 분리한 뒤 두 story의 상태다.
 */
data class ApplyStorySplitCommand(
    val storyId: StoryId,
    val newStoryId: StoryId,
    val newsIds: List<UUID>,
    val snapshot: StorySnapshot,
    val newSnapshot: StorySnapshot,
    val splitAt: Instant
) {
    init {
        require(storyId != newStoryId) { "story는 자신으로 분리될 수 없습니다: ${storyId.value}" }
        require(newsIds.isNotEmpty()) { "분리한 기사는 하나 이상이어야 합니다: ${storyId.value}" }
    }
}
