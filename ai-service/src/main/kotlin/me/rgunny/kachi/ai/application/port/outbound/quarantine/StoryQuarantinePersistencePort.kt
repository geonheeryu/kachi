package me.rgunny.kachi.ai.application.port.outbound.quarantine

import me.rgunny.kachi.ai.application.port.outbound.quarantine.model.StoryQuarantineCursor
import me.rgunny.kachi.ai.domain.outbox.AiOutbox
import me.rgunny.kachi.ai.domain.quarantine.StoryQuarantine
import me.rgunny.kachi.ai.domain.quarantine.StoryQuarantineStatus
import me.rgunny.kachi.ai.domain.story.AiStory
import me.rgunny.kachi.ai.domain.story.StoryId

/**
 * story 격리 기록 저장소 출력 포트.
 *
 * 격리와 해제는 story의 전이와 한 트랜잭션으로 쓴다.
 * 저장된 story의 version이 기대값과 다르면 아무것도 쓰지 않고 false를 돌려준다.
 */
interface StoryQuarantinePersistencePort {

    /**
     * 한 story의 가장 최근 격리 기록(격리된 적이 없으면 null)을 찾는 함수.
     */
    suspend fun findLatest(storyId: StoryId): StoryQuarantine?

    suspend fun findAll(status: StoryQuarantineStatus): List<StoryQuarantine>

    /**
     * 상태가 [status]인 기록을 [after] 다음부터 최근에 격리한 순으로 읽는 함수.
     */
    suspend fun findPage(
        status: StoryQuarantineStatus,
        after: StoryQuarantineCursor?,
        limit: Int
    ): List<StoryQuarantine>

    /**
     * 새 격리 기록과 격리된 [story], 발행 대기 이벤트를 쓰는 함수.
     */
    suspend fun saveQuarantined(
        quarantine: StoryQuarantine,
        story: AiStory,
        expectedStoryVersion: Long,
        outbox: AiOutbox
    ): Boolean

    /**
     * 닫힌 격리 기록과 격리가 풀린 [story]를 쓰는 함수.
     */
    suspend fun saveClosed(
        quarantine: StoryQuarantine,
        story: AiStory,
        expectedStoryVersion: Long
    ): Boolean
}
