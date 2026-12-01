package me.rgunny.kachi.story.application.port.outbound.story

import me.rgunny.kachi.story.application.port.outbound.story.model.ReorganizeOutcome
import me.rgunny.kachi.story.domain.NewsId
import me.rgunny.kachi.story.domain.Story
import me.rgunny.kachi.story.domain.outbox.StoryOutbox

/**
 * story 사이의 기사 재편성을 한 트랜잭션에 쓰는 출력 포트.
 *
 * 두 story 상태, 기사 소속, outbox 행, 처리한 요청 기록은 함께 남거나 함께 남지 않는다. replica set 전제다(ADR 017).
 */
interface StoryReorganizePersistencePort {

    /**
     * [source]의 기사 전부를 [target]으로 옮기고 두 story와 outbox 행을 쓴다.
     *
     * 저장된 version이 [expectedTargetVersion]·[expectedSourceVersion]과 하나라도 다르면 [ReorganizeOutcome.STORY_CHANGED]다.
     */
    suspend fun merge(
        target: Story,
        source: Story,
        expectedTargetVersion: Long,
        expectedSourceVersion: Long,
        outbox: StoryOutbox
    ): ReorganizeOutcome

    /**
     * [movedNewsIds]의 기사를 [newStory]로 옮기고 두 story와 [outboxes]를 쓴다.
     *
     * [requestId]는 이 분리를 일으킨 요청의 식별자이고, 요청 없이 나누면 null이다.
     * null이 아니면 처리한 요청으로 함께 기록하고, 이미 기록돼 있으면 [ReorganizeOutcome.REQUEST_ALREADY_PROCESSED]다.
     * 저장된 version이 [expectedVersion]과 다르면 [ReorganizeOutcome.STORY_CHANGED]다.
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
     * 거절한 분리 요청의 [requestId]를 처리한 요청으로 기록하고 [outboxes]를 쓴다.
     *
     * story와 기사 소속은 바꾸지 않는다.
     * [requestId]가 이미 기록돼 있으면 [ReorganizeOutcome.REQUEST_ALREADY_PROCESSED]다.
     */
    suspend fun rejectSplit(requestId: String, outboxes: List<StoryOutbox>): ReorganizeOutcome
}
