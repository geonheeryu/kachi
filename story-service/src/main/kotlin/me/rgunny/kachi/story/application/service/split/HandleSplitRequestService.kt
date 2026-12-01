package me.rgunny.kachi.story.application.service.split

import java.time.Clock
import java.time.Instant
import me.rgunny.kachi.story.application.exception.StoryOperationErrorCode
import me.rgunny.kachi.story.application.exception.StoryOperationException
import me.rgunny.kachi.story.application.port.inbound.split.HandleSplitRequestUseCase
import me.rgunny.kachi.story.application.port.inbound.split.model.HandleSplitRequestCommand
import me.rgunny.kachi.story.application.port.inbound.split.model.HandleSplitRequestResult
import me.rgunny.kachi.story.application.port.outbound.outbox.StoryOutboxEventSerializer
import me.rgunny.kachi.story.application.port.outbound.outbox.model.StorySplitRejectedEvent
import me.rgunny.kachi.story.application.port.outbound.outbox.model.toOutbox
import me.rgunny.kachi.story.application.port.outbound.story.StoryArticlePersistencePort
import me.rgunny.kachi.story.application.port.outbound.story.StoryPersistencePort
import me.rgunny.kachi.story.application.port.outbound.story.StoryReorganizePersistencePort
import me.rgunny.kachi.story.application.port.outbound.story.model.ReorganizeOutcome
import me.rgunny.kachi.story.application.service.assembly.AssemblyPolicy
import me.rgunny.kachi.story.domain.AutoSplitDecision
import me.rgunny.kachi.story.domain.NewsId
import me.rgunny.kachi.story.domain.SplitRejectionReason
import me.rgunny.kachi.story.domain.Story
import me.rgunny.kachi.story.domain.StoryArticle
import me.rgunny.kachi.story.domain.StoryId
import me.rgunny.kachi.story.domain.outbox.StoryOutbox
import org.slf4j.LoggerFactory
import org.springframework.stereotype.Service

/**
 * 분리 요청 하나를 판정해 나누거나 거절하는 유스케이스.
 *
 * 요청의 모든 기사는 `StorySplitEvent`나 `StorySplitRejectedEvent` 가운데 정확히 한 곳에 실린다.
 * 분리 또는 거절, 응답 outbox 행, 처리한 requestId 기록은 한 번의 쓰기다.
 * 이미 처리한 requestId는 아무것도 쓰지 않고 `replayed` 결과를 돌려준다.
 * 쓰는 사이 story가 바뀌면 [StoryOperationException]([StoryOperationErrorCode.REORGANIZE_CONFLICT])을 던진다.
 */
@Service
class HandleSplitRequestService(
    private val storyPersistencePort: StoryPersistencePort,
    private val storyArticlePersistencePort: StoryArticlePersistencePort,
    private val reorganizePersistencePort: StoryReorganizePersistencePort,
    private val splitWriter: StorySplitWriter,
    private val eventSerializer: StoryOutboxEventSerializer,
    private val assemblyPolicy: AssemblyPolicy,
    private val clock: Clock
) : HandleSplitRequestUseCase {

    override suspend fun handle(command: HandleSplitRequestCommand): HandleSplitRequestResult {
        val now = Instant.now(clock)
        val requestedNewsIds = command.newsIds.toSet()
        val story = storyPersistencePort.findById(command.storyId)
            ?: return reject(command, mapOf(SplitRejectionReason.NOT_IN_STORY to requestedNewsIds), now)
        val articles = storyArticlePersistencePort.findByStory(story.id)
        val decision = AutoSplitDecision.decide(
            story = story,
            articles = articles,
            requestedNewsIds = requestedNewsIds,
            thetaHigh = assemblyPolicy.thetaHigh
        )
        if (!decision.accepted) {
            return reject(command, decision.rejectedNewsIds, now)
        }

        return split(command, story, articles, decision, now)
    }

    private suspend fun split(
        command: HandleSplitRequestCommand,
        story: Story,
        articles: List<StoryArticle>,
        decision: AutoSplitDecision,
        now: Instant
    ): HandleSplitRequestResult {
        val newStoryId = StoryId.newId()
        val moved = articles.filter { it.newsId in decision.movedNewsIds }.map { it.reassign(newStoryId) }
        val remaining = articles.filterNot { it.newsId in decision.movedNewsIds }
        val newStory = Story.open(moved.first(), now, parentStoryId = story.id)
            .recomposeAfterAutoSplit(moved, story.id, now)
        val original = story.recomposeAfterAutoSplit(remaining, newStoryId, now)

        val outcome = splitWriter.write(
            original = original,
            expectedVersion = story.version,
            newStory = newStory,
            moved = moved,
            extraOutboxes = rejectionOutboxesOf(command, decision.rejectedNewsIds, now),
            requestId = command.requestId,
            now = now
        )

        return when (outcome) {
            ReorganizeOutcome.REORGANIZED -> HandleSplitRequestResult(
                newStoryId = newStory.id,
                movedArticleCount = moved.size,
                rejectedArticleCounts = decision.rejectedNewsIds.mapValues { it.value.size },
                replayed = false
            )
            ReorganizeOutcome.STORY_CHANGED -> throw StoryOperationException(
                errorCode = StoryOperationErrorCode.REORGANIZE_CONFLICT,
                detail = "storyId=${story.id.value}, requestId=${command.requestId}"
            )
            ReorganizeOutcome.REQUEST_ALREADY_PROCESSED -> replayed(command)
        }
    }

    private suspend fun reject(
        command: HandleSplitRequestCommand,
        rejectedNewsIds: Map<SplitRejectionReason, Set<NewsId>>,
        now: Instant
    ): HandleSplitRequestResult {
        val outcome = reorganizePersistencePort.rejectSplit(
            requestId = command.requestId,
            outboxes = rejectionOutboxesOf(command, rejectedNewsIds, now)
        )
        if (outcome == ReorganizeOutcome.REQUEST_ALREADY_PROCESSED) {
            return replayed(command)
        }
        check(outcome == ReorganizeOutcome.REORGANIZED) { "분리 요청 거절 기록의 결과가 아닙니다: $outcome" }

        log.info(
            "Story split request rejected: storyId={}, requestId={}, reasons={}",
            command.storyId.value,
            command.requestId,
            rejectedNewsIds.mapValues { it.value.size }
        )

        return HandleSplitRequestResult(
            newStoryId = null,
            movedArticleCount = 0,
            rejectedArticleCounts = rejectedNewsIds.mapValues { it.value.size },
            replayed = false
        )
    }

    private fun replayed(command: HandleSplitRequestCommand): HandleSplitRequestResult {
        log.info(
            "Story split request replayed: storyId={}, requestId={}",
            command.storyId.value,
            command.requestId
        )

        return HandleSplitRequestResult.replayed()
    }

    /**
     * 거절 사유마다 `StorySplitRejectedEvent` 하나의 outbox 행을 만든다.
     */
    private fun rejectionOutboxesOf(
        command: HandleSplitRequestCommand,
        rejectedNewsIds: Map<SplitRejectionReason, Set<NewsId>>,
        now: Instant
    ): List<StoryOutbox> {
        return rejectedNewsIds.map { (reason, newsIds) ->
            val event = StorySplitRejectedEvent(
                requestId = command.requestId,
                storyId = command.storyId.value,
                newsIds = newsIds.map { it.value },
                reason = reason,
                rejectedAt = now
            )

            event.toOutbox(payload = eventSerializer.serialize(event), now = now)
        }
    }

    private companion object {
        val log = LoggerFactory.getLogger(HandleSplitRequestService::class.java)
    }
}
