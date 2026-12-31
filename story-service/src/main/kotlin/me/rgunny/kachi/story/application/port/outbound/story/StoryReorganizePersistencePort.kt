package me.rgunny.kachi.story.application.port.outbound.story

import me.rgunny.kachi.story.application.port.outbound.story.model.ReorganizeOutcome
import me.rgunny.kachi.story.domain.NewsId
import me.rgunny.kachi.story.domain.Story
import me.rgunny.kachi.story.domain.outbox.StoryOutbox

/**
 * story 사이의 기사 재편성을 한 트랜잭션에 쓰는 출력 포트.
 */
interface StoryReorganizePersistencePort {

    /**
     * [source]의 기사 전부를 [target]으로 옮기고 두 story의 전이, outbox 행과 함께 쓰는 함수.
     */
    suspend fun merge(
        target: Story,
        source: Story,
        expectedTargetVersion: Long,
        expectedSourceVersion: Long,
        outbox: StoryOutbox
    ): ReorganizeOutcome

    /**
     * [movedNewsIds]의 기사를 [newStory]로 옮기고 두 story의 전이, [outboxes], 처리한 [requestId]를 함께 쓰는 함수(요청 없이 나누면 [requestId]는 null).
     */
    suspend fun split(
        original: Story,
        expectedVersion: Long,
        newStory: Story,
        movedNewsIds: List<NewsId>,
        outboxes: List<StoryOutbox>,
        requestId: String?
    ): ReorganizeOutcome

    /**
     * 거절한 분리 요청의 [requestId]와 [outboxes]를 함께 쓰는 함수.
     */
    suspend fun rejectSplit(requestId: String, outboxes: List<StoryOutbox>): ReorganizeOutcome
}
