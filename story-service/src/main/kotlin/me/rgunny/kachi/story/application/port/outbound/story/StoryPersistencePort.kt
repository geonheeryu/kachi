package me.rgunny.kachi.story.application.port.outbound.story

import java.time.Instant
import me.rgunny.kachi.story.domain.Story
import me.rgunny.kachi.story.domain.StoryId
import me.rgunny.kachi.story.domain.StoryStatus

/**
 * story 저장소 출력 포트.
 */
interface StoryPersistencePort {

    suspend fun save(story: Story): Story

    suspend fun findById(id: StoryId): Story?

    suspend fun findByIds(ids: Collection<StoryId>): List<Story>

    /**
     * 저장된 version이 [expectedVersion]일 때만 전이 결과를 쓰는 함수(쓰지 못했으면 false).
     */
    suspend fun update(story: Story, expectedVersion: Long): Boolean

    /**
     * `lastArticleAt`이 [threshold] 이전인 OPEN story를 오래된 순으로 읽는 함수.
     */
    suspend fun findOpenWithLastArticleBefore(threshold: Instant, limit: Int): List<Story>

    /**
     * 상태와 시작 시각으로 story를 최근 순으로 읽는 함수(null인 조건은 거르지 않음).
     */
    suspend fun find(status: StoryStatus?, openedAfter: Instant?, limit: Int): List<Story>
}
