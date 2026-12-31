package me.rgunny.kachi.ai.application.port.outbound.story

import me.rgunny.kachi.ai.domain.story.AiStory
import me.rgunny.kachi.ai.domain.story.StoryId
import java.time.Instant

/**
 * story 상태 사본 저장소 출력 포트.
 *
 * 갱신은 저장된 version이 기대값일 때만 쓰는 CAS다.
 */
interface AiStoryPersistencePort {

    suspend fun findByStoryId(storyId: StoryId): AiStory?

    suspend fun save(story: AiStory): AiStory

    /**
     * 저장된 version이 [expectedVersion]일 때만 갱신한다.
     */
    suspend fun update(story: AiStory, expectedVersion: Long): Boolean

    /**
     * [excluded]에 없는 story에서 요약되지 않은 기사가 붙은 가장 이른 시각(기다리는 기사가 없으면 null)을 찾는 함수.
     */
    suspend fun findOldestPendingAt(excluded: Set<StoryId>): Instant?

    /**
     * 흡수된 story와 흡수한 story의 전이, 기사의 소속 이동을 한 트랜잭션으로 쓰는 함수.
     *
     * 흡수된 story의 워터마크 위에서 요약할 기사만 옮기고, 일련번호에 [seqOffset]을 더한다.
     * 두 story 중 하나라도 CAS에 실패하면 아무것도 쓰지 않고 false를 돌려준다.
     */
    suspend fun merge(
        absorbed: AiStory,
        expectedAbsorbedVersion: Long,
        absorbing: AiStory,
        expectedAbsorbingVersion: Long,
        seqOffset: Long
    ): Boolean
}
