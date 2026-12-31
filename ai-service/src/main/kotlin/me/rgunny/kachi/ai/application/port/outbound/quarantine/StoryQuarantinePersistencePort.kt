package me.rgunny.kachi.ai.application.port.outbound.quarantine

import me.rgunny.kachi.ai.application.port.outbound.quarantine.model.StoryQuarantineCursor
import me.rgunny.kachi.ai.domain.outbox.AiOutbox
import me.rgunny.kachi.ai.domain.quarantine.StoryQuarantine
import me.rgunny.kachi.ai.domain.quarantine.StoryQuarantineStatus
import me.rgunny.kachi.ai.domain.story.AiStory
import me.rgunny.kachi.ai.domain.story.StoryId

/**
 * story 격리 기록 저장소 출력 포트.
 */
interface StoryQuarantinePersistencePort {

    /**
     * 한 story의 가장 최근 격리 기록(격리된 적이 없으면 null)을 찾는 함수.
     */
    suspend fun findLatest(storyId: StoryId): StoryQuarantine?

    /**
     * 상태가 [status]인 기록을 [after] 다음부터 최근에 격리한 순으로 읽는 함수.
     */
    suspend fun findPage(
        status: StoryQuarantineStatus,
        after: StoryQuarantineCursor?,
        limit: Int
    ): List<StoryQuarantine>

    /**
     * 새 격리 기록과 격리된 [story], 발행 대기 이벤트를 한 트랜잭션으로 쓰는 함수(story의 version이 다르면 false).
     */
    suspend fun saveQuarantined(
        quarantine: StoryQuarantine,
        story: AiStory,
        expectedStoryVersion: Long,
        outbox: AiOutbox
    ): Boolean

    /**
     * 닫힌 격리 기록과 격리가 풀린 [story]를 한 트랜잭션으로 쓰는 함수(story의 version이 다르면 false).
     */
    suspend fun saveClosed(
        quarantine: StoryQuarantine,
        story: AiStory,
        expectedStoryVersion: Long
    ): Boolean
}
