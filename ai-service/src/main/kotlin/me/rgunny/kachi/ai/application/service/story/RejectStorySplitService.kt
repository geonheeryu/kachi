package me.rgunny.kachi.ai.application.service.story

import java.time.Clock
import java.time.Instant
import me.rgunny.kachi.ai.application.exception.StoryRecordConflictException
import me.rgunny.kachi.ai.application.port.inbound.story.RejectStorySplitUseCase
import me.rgunny.kachi.ai.application.port.inbound.story.model.RejectStorySplitCommand
import me.rgunny.kachi.ai.application.port.inbound.story.model.RejectStorySplitResult
import me.rgunny.kachi.ai.application.port.outbound.story.AiStoryArticlePersistencePort
import me.rgunny.kachi.ai.application.port.outbound.story.AiStoryPersistencePort
import me.rgunny.kachi.ai.application.port.outbound.story.model.StoryArticleChange
import me.rgunny.kachi.ai.application.port.outbound.story.model.StoryArticleChanges
import me.rgunny.kachi.ai.application.port.outbound.story.model.StoryChange
import me.rgunny.kachi.ai.domain.story.AiStoryArticle
import me.rgunny.kachi.ai.domain.story.SplitRejectionReason
import me.rgunny.kachi.ai.domain.story.SummarySchedulePolicy
import org.slf4j.LoggerFactory
import org.springframework.stereotype.Service

/**
 * 분리 요청의 거절을 받아 응답을 기다리던 기사를 놓여 있는 story의 새 일련번호로 되돌리는 유스케이스.
 *
 * 응답을 기다리는 기사는 병합이 함께 옮기므로 놓여 있는 story는 흡수되지 않은 story다.
 */
@Service
class RejectStorySplitService(
    private val aiStoryPersistencePort: AiStoryPersistencePort,
    private val aiStoryArticlePersistencePort: AiStoryArticlePersistencePort,
    private val schedule: SummarySchedulePolicy,
    private val clock: Clock
) : RejectStorySplitUseCase {

    override suspend fun reject(command: RejectStorySplitCommand): RejectStorySplitResult {
        repeat(MAX_CAS_ATTEMPTS) {
            val now = Instant.now(clock)

            // 1. 이 요청의 응답을 기다리는 기사만 고른다.
            val awaiting = aiStoryArticlePersistencePort.findByNewsIds(command.newsIds)
                .filter { it.split.requestId == command.requestId }

            // 2. 놓여 있는 story에서 새 일련번호를 주고 함께 쓴다. 경합에서 지면 다시 읽는다.
            if (awaiting.isNotEmpty() && !aiStoryPersistencePort.saveChanges(returnOf(awaiting, command.reason, now))) {
                return@repeat
            }
            log.info(
                "Story split rejected: storyId={}, requestId={}, reason={}, requested={}, returned={}",
                command.storyId.value,
                command.requestId,
                command.reason,
                command.newsIds.size,
                awaiting.size
            )

            return RejectStorySplitResult(returnedCount = awaiting.size)
        }

        throw StoryRecordConflictException(storyId = command.storyId, attempts = MAX_CAS_ATTEMPTS)
    }

    /**
     * [awaiting]의 기사를 놓여 있는 story마다 새 일련번호의 미요약 기사로 되돌리는 이동을 만드는 함수.
     */
    private suspend fun returnOf(
        awaiting: List<AiStoryArticle>,
        reason: SplitRejectionReason,
        now: Instant
    ): StoryArticleChanges {
        val moves = mutableListOf<StoryArticleChange>()
        val changes = awaiting.groupBy { it.storyId }.map { (storyId, articles) ->
            val story = checkNotNull(aiStoryPersistencePort.findByStoryId(storyId)) {
                "기사가 놓인 story 상태가 없습니다: ${storyId.value}"
            }
            val returned = articles.sortedBy { it.seq }.mapIndexed { index, article ->
                StoryArticleChange(before = article, after = article.returnFromSplit(story.nextSeq + index, reason))
            }
            moves += returned

            StoryChange(
                story = story.moveIn(
                    arriving = returned.map { it.after },
                    unnotified = emptyList(),
                    snapshot = null,
                    schedule = schedule,
                    now = now
                ),
                expectedVersion = story.version
            )
        }

        return StoryArticleChanges(stories = changes, articles = moves, outboxes = emptyList())
    }

    private companion object {
        val log = LoggerFactory.getLogger(RejectStorySplitService::class.java)

        /** CAS 경합 재시도 상한. */
        const val MAX_CAS_ATTEMPTS = 3
    }
}
