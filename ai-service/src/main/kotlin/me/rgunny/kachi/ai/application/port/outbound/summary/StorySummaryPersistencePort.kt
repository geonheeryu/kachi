package me.rgunny.kachi.ai.application.port.outbound.summary

import me.rgunny.kachi.ai.domain.outbox.AiOutbox
import me.rgunny.kachi.ai.domain.story.AiStory
import me.rgunny.kachi.ai.domain.story.StoryId
import me.rgunny.kachi.ai.domain.summary.StorySummary

/**
 * story 요약 버전 저장소 출력 포트.
 */
interface StorySummaryPersistencePort {

    suspend fun findLatest(storyId: StoryId): StorySummary?

    /**
     * story의 요약 버전을 최신 순으로 읽는 함수.
     */
    suspend fun findByStory(storyId: StoryId, limit: Int): List<StorySummary>

    /** story의 가장 최근 `DEVELOPMENT` 버전(없으면 null)을 읽는 함수. */
    suspend fun findLatestDevelopment(storyId: StoryId): StorySummary?

    /**
     * 요약 버전, story 상태 CAS, 발행 대기 이벤트를 한 트랜잭션으로 쓰는 함수(그사이 story가 바뀌었거나 같은 버전이 이미 있으면 false).
     */
    suspend fun saveVersion(
        summary: StorySummary,
        story: AiStory,
        expectedStoryVersion: Long,
        outboxes: List<AiOutbox>
    ): Boolean
}
