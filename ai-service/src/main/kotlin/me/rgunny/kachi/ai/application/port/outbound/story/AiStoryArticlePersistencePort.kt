package me.rgunny.kachi.ai.application.port.outbound.story

import java.util.UUID
import me.rgunny.kachi.ai.application.port.outbound.story.model.ExcludedArticleCursor
import me.rgunny.kachi.ai.application.port.outbound.story.model.RecordStoryArticleOutcome
import me.rgunny.kachi.ai.application.port.outbound.story.model.WaitingArticles
import me.rgunny.kachi.ai.domain.story.AiStory
import me.rgunny.kachi.ai.domain.story.AiStoryArticle
import me.rgunny.kachi.ai.domain.story.PendingArticles
import me.rgunny.kachi.ai.domain.story.StoryId
import me.rgunny.kachi.ai.domain.story.StoryTitleKey

/**
 * 기사 사본 저장소 출력 포트.
 *
 * newsId는 전역 unique다.
 * 기사 한 건은 story 하나에만 속한다.
 */
interface AiStoryArticlePersistencePort {

    /**
     * 첫 기사와 새 story 상태를 한 트랜잭션으로 저장한다.
     */
    suspend fun openStory(story: AiStory, article: AiStoryArticle): RecordStoryArticleOutcome

    /**
     * 기사 insert와 story 상태 CAS 갱신을 한 트랜잭션으로 쓴다.
     */
    suspend fun attach(
        article: AiStoryArticle,
        story: AiStory,
        expectedVersion: Long
    ): RecordStoryArticleOutcome

    /**
     * 일련번호가 [afterSeq]보다 크고 [throughSeq] 이하인 요약할 기사를 일련번호 순으로 읽는 함수.
     */
    suspend fun findActive(
        storyId: StoryId,
        afterSeq: Long,
        throughSeq: Long,
        limit: Int
    ): List<AiStoryArticle>

    /**
     * 일련번호가 [afterSeq]보다 크고 [throughSeq] 이하인 요약할 기사를 세는 함수.
     */
    suspend fun countActive(storyId: StoryId, afterSeq: Long, throughSeq: Long): Int

    /**
     * [newsIds]의 기사를 순서 없이 읽는 함수.
     *
     * 사본이 없는 기사는 결과에서 빠진다.
     */
    suspend fun findByNewsIds(newsIds: Collection<UUID>): List<AiStoryArticle>

    /**
     * story에서 분리 응답을 기다리는 기사를 일련번호 순으로 읽는 함수.
     */
    suspend fun findSplitPending(storyId: StoryId): List<AiStoryArticle>

    /**
     * [afterSeq] 뒤에서 요약을 기다리는 기사를 [excluding]의 기사를 빼고 세는 함수.
     */
    suspend fun measurePending(
        storyId: StoryId,
        afterSeq: Long,
        excluding: Collection<UUID> = emptyList()
    ): PendingArticles

    /**
     * 모든 story에서 분리 응답을 기다리는 기사를 요청한 시각과 함께 세는 함수.
     */
    suspend fun measureSplitPending(): WaitingArticles

    /**
     * 관리자가 확인하지 않은 제외 기사를 제외한 시각과 함께 세는 함수.
     */
    suspend fun measureUnreviewedExclusions(): WaitingArticles

    /**
     * 확인 여부가 [acknowledged]인 제외 기사를 [after] 다음부터 최근에 제외한 순으로 읽는 함수.
     */
    suspend fun findExcluded(acknowledged: Boolean, after: ExcludedArticleCursor?, limit: Int): List<AiStoryArticle>

    /**
     * story에 지금 속한 요약했거나 요약할 기사 가운데 제목이 같은 것이 있는지 확인하는 함수.
     */
    suspend fun existsTitle(storyId: StoryId, titleKey: StoryTitleKey): Boolean
}
