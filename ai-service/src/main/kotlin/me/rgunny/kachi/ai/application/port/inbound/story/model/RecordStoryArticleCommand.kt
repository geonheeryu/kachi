package me.rgunny.kachi.ai.application.port.inbound.story.model

import java.time.Instant
import java.util.UUID
import me.rgunny.kachi.ai.domain.story.StoryId
import me.rgunny.kachi.ai.domain.story.StorySnapshot

/**
 * story에 붙은 기사 하나를 사본으로 기록하라는 명령.
 *
 * [snapshot]은 기사를 붙인 뒤 [storyId]의 상태다.
 */
data class RecordStoryArticleCommand(
    val storyId: StoryId,
    val newsId: UUID,
    val source: String,
    val title: String,
    val excerpt: String,
    val url: String,
    val publishedAt: Instant,
    val collectedAt: Instant,
    val snapshot: StorySnapshot,
    val attachedAt: Instant
)
