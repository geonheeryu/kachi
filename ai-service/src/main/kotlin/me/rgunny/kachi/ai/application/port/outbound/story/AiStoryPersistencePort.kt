package me.rgunny.kachi.ai.application.port.outbound.story

import me.rgunny.kachi.ai.domain.story.AiStory
import me.rgunny.kachi.ai.domain.story.StoryId
import java.time.Instant
import me.rgunny.kachi.ai.application.port.outbound.story.model.StoryArticleChanges
import me.rgunny.kachi.ai.application.port.outbound.story.model.StoryMerge

/**
 * story 상태 사본 저장소 출력 포트.
 *
 * 갱신은 저장된 version이 기대값일 때만 쓰는 CAS다.
 */
interface AiStoryPersistencePort {

    suspend fun findByStoryId(storyId: StoryId): AiStory?

    /**
     * 예정 시각이 [now]까지 온 story 가운데 맡은 워커가 없고 예정 시각이 가장 이른 하나(없으면 null)를 찾는 함수.
     */
    suspend fun findDue(now: Instant): AiStory?

    suspend fun save(story: AiStory): AiStory

    /**
     * 저장된 version이 [expectedVersion]일 때만 갱신한다.
     */
    suspend fun update(story: AiStory, expectedVersion: Long): Boolean

    /**
     * 격리되지 않은 story에서 요약되지 않은 기사가 붙은 가장 이른 시각(기다리는 기사가 없으면 null)을 찾는 함수.
     */
    suspend fun findOldestPendingAt(): Instant?

    /**
     * 흡수된 story와 흡수한 story의 전이, 기사의 소속 이동을 한 트랜잭션으로 쓰는 함수.
     *
     * 흡수된 story의 워터마크 위에서 요약할 기사와 제외한 기사를 옮긴다.
     * 저장된 story나 기사가 읽은 때와 다르면 아무것도 쓰지 않고 false를 돌려준다.
     */
    suspend fun merge(merge: StoryMerge): Boolean

    /**
     * story와 기사의 전이, 발행 대기 이벤트를 한 트랜잭션으로 쓰는 함수.
     *
     * 저장된 story나 기사가 읽은 때와 다르면 아무것도 쓰지 않고 false를 돌려준다.
     */
    suspend fun saveChanges(changes: StoryArticleChanges): Boolean
}
