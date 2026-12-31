package me.rgunny.kachi.ai.application.port.outbound.story

import java.time.Instant
import me.rgunny.kachi.ai.application.port.outbound.story.model.QuarantinedStories
import me.rgunny.kachi.ai.application.port.outbound.story.model.StoryArticleChanges
import me.rgunny.kachi.ai.application.port.outbound.story.model.StoryMerge
import me.rgunny.kachi.ai.domain.story.AiStory
import me.rgunny.kachi.ai.domain.story.StoryId

/**
 * story 상태 사본 저장소 출력 포트.
 */
interface AiStoryPersistencePort {

    suspend fun findByStoryId(storyId: StoryId): AiStory?

    /**
     * 예정 시각이 [now]까지 온 story 가운데 맡은 워커가 없고 예정 시각이 가장 이른 하나(없으면 null)를 찾는 함수.
     */
    suspend fun findDue(now: Instant): AiStory?

    suspend fun save(story: AiStory): AiStory

    /**
     * 저장된 version이 [expectedVersion]일 때만 갱신하는 함수(다르면 false).
     */
    suspend fun update(story: AiStory, expectedVersion: Long): Boolean

    /**
     * 격리되지 않은 story에서 요약되지 않은 기사가 붙은 가장 이른 시각(기다리는 기사가 없으면 null)을 찾는 함수.
     */
    suspend fun findOldestPendingAt(): Instant?

    /**
     * 예정 시각이 [now]까지 왔고 맡은 워커가 없는 story들이 요약을 기다리기 시작한 가장 이른 시각(그런 story가 없으면 null)을 찾는 함수.
     */
    suspend fun findOldestDueSince(now: Instant): Instant?

    suspend fun measureQuarantined(): QuarantinedStories

    /**
     * 흡수된 story와 흡수한 story의 전이, 기사의 소속 이동을 한 트랜잭션으로 쓰는 함수(읽은 뒤 바뀐 것이 있으면 false).
     */
    suspend fun merge(merge: StoryMerge): Boolean

    /**
     * story와 기사의 전이, 발행 대기 이벤트를 한 트랜잭션으로 쓰는 함수(읽은 뒤 바뀐 것이 있으면 false).
     */
    suspend fun saveChanges(changes: StoryArticleChanges): Boolean
}
