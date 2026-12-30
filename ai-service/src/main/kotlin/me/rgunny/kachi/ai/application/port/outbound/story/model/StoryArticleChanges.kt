package me.rgunny.kachi.ai.application.port.outbound.story.model

import me.rgunny.kachi.ai.domain.outbox.AiOutbox

/**
 * 한 트랜잭션으로 쓸 story와 기사의 전이, 발행 대기 이벤트.
 */
data class StoryArticleChanges(
    val stories: List<StoryChange>,
    val articles: List<StoryArticleChange>,
    val outboxes: List<AiOutbox>
)
