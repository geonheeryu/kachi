package me.rgunny.kachi.ai.application.service.summary

import java.time.Clock
import java.time.Duration
import java.time.Instant
import me.rgunny.kachi.ai.application.port.inbound.summary.model.StorySummaryOutcome
import me.rgunny.kachi.ai.application.port.outbound.outbox.AiOutboxEventSerializer
import me.rgunny.kachi.ai.application.port.outbound.outbox.model.StorySummaryCreatedEvent
import me.rgunny.kachi.ai.application.port.outbound.outbox.model.toOutbox
import me.rgunny.kachi.ai.application.port.outbound.story.AiStoryArticlePersistencePort
import me.rgunny.kachi.ai.application.port.outbound.story.AiStoryPersistencePort
import me.rgunny.kachi.ai.application.port.outbound.story.model.StoryArticleChanges
import me.rgunny.kachi.ai.application.port.outbound.story.model.StoryChange
import me.rgunny.kachi.ai.application.port.outbound.summary.StorySummaryMetricsPort
import me.rgunny.kachi.ai.application.port.outbound.summary.StorySummaryPersistencePort
import me.rgunny.kachi.ai.application.port.outbound.summary.model.DraftDiscardReason
import me.rgunny.kachi.ai.application.service.story.ExcludedArticleNotifier
import me.rgunny.kachi.ai.domain.outbox.AiOutbox
import me.rgunny.kachi.ai.domain.story.AiStory
import me.rgunny.kachi.ai.domain.story.SummaryRound
import me.rgunny.kachi.ai.domain.story.SummaryRoundPolicy
import me.rgunny.kachi.ai.domain.story.SummarySchedulePolicy
import me.rgunny.kachi.ai.domain.summary.StoryDevelopmentKind
import me.rgunny.kachi.ai.domain.summary.StorySummary
import org.slf4j.LoggerFactory
import org.springframework.stereotype.Component

/**
 * 더 읽을 기사가 없는 라운드를 요약 버전으로 확정하는 component.
 *
 * 초안에 실은 기사 수가 저장된 기사 수와 다르면 확정하지 않고 라운드를 다시 연다.
 */
@Component
class SummaryRoundCloser(
    private val writer: ClaimedStoryWriter,
    private val quarantiner: StoryQuarantiner,
    private val excludedArticleNotifier: ExcludedArticleNotifier,
    private val aiStoryPersistencePort: AiStoryPersistencePort,
    private val aiStoryArticlePersistencePort: AiStoryArticlePersistencePort,
    private val storySummaryPersistencePort: StorySummaryPersistencePort,
    private val aiOutboxEventSerializer: AiOutboxEventSerializer,
    private val metrics: StorySummaryMetricsPort,
    private val roundPolicy: SummaryRoundPolicy,
    private val workerPolicy: SummaryWorkerPolicy,
    private val schedule: SummarySchedulePolicy,
    private val clock: Clock
) {

    suspend fun close(story: AiStory): SummaryProgress {
        return writer.write(story) { current ->
            val now = Instant.now(clock)
            val round = roundOf(current)
            val active = aiStoryArticlePersistencePort.countActive(
                storyId = current.storyId,
                afterSeq = current.summarizedThroughSeq,
                throughSeq = round.cutSeq
            )

            when {
                active == round.coveredCount -> confirm(current, round, now)
                current.canRestartRound(roundPolicy) -> restart(current, round, active, now)?.also {
                    if (current.drafted) metrics.recordDiscardedDraft(DraftDiscardReason.ARTICLE_COUNT_MISMATCH)
                }
                else -> quarantiner.ofInconsistentRound(current, now)
            }
        }
    }

    /**
     * 워터마크를 라운드의 끝으로 옮기고, 초안이 있으면 버전과 이벤트를 함께 저장하는 함수.
     */
    private suspend fun confirm(story: AiStory, round: SummaryRound, now: Instant): SummaryProgress? {
        val finished = story.finishRound(now)
        val closed = finished.closeRound(
            remaining = aiStoryArticlePersistencePort.measurePending(story.storyId, round.cutSeq),
            schedule = schedule,
            now = now
        )
        val exclusionNotice = excludedArticleNotifier.noticeOf(
            story = closed,
            newsIds = story.unnotifiedExclusions,
            cutSeq = round.cutSeq,
            now = now
        )
        if (round.draft == null) {
            return saveWithoutVersion(story, closed, exclusionNotice)
        }

        val summary = StorySummary.ofRound(
            story = finished,
            latest = storySummaryPersistencePort.findLatest(story.storyId),
            latestDevelopment = storySummaryPersistencePort.findLatestDevelopment(story.storyId),
            createdAt = now
        )
        val saved = storySummaryPersistencePort.saveVersion(
            summary = summary,
            story = closed,
            expectedStoryVersion = story.version,
            outboxes = listOfNotNull(createdNotice(summary, round), exclusionNotice)
        )
        if (!saved) {
            return null
        }
        metrics.recordVersion(
            kind = summary.developmentKind,
            judged = round.kind,
            delay = Duration.between(story.oldestPendingAt ?: now, now)
        )
        log.info(
            "Story summary created: storyId={}, version={}, developmentKind={}, judgedKind={}, articles={}, fromSeq={}, throughSeq={}, pending={}",
            story.storyId.value,
            summary.version,
            summary.developmentKind,
            round.kind,
            summary.newArticleCount,
            summary.fromSeq,
            summary.throughSeq,
            closed.pendingCount
        )

        return SummaryEnded(StorySummaryOutcome.VERSION_CREATED)
    }

    /**
     * 초안을 버리고 저장된 기사로 라운드를 다시 여는 함수.
     *
     * 남은 기사가 없으면 라운드를 열지 않고 끝낸다.
     */
    private suspend fun restart(story: AiStory, round: SummaryRound, active: Int, now: Instant): SummaryProgress? {
        val remaining = aiStoryArticlePersistencePort.measurePending(story.storyId, story.summarizedThroughSeq)
        val restarted = story.restartRound(remaining = remaining, now = now)
        log.warn(
            "Summary round restarted by article count mismatch: storyId={}, covered={}, stored={}, cutSeq={}, restarts={}",
            story.storyId.value,
            round.coveredCount,
            active,
            round.cutSeq,
            restarted.roundRestarts
        )
        if (restarted.round == null) {
            val exclusionNotice = excludedArticleNotifier.noticeOf(
                story = restarted,
                newsIds = story.unnotifiedExclusions,
                cutSeq = restarted.lastSeq,
                now = now
            )

            return saveWithoutVersion(story, restarted, exclusionNotice)
        }
        val extended = workerPolicy.extend(restarted, now)

        return if (aiStoryPersistencePort.update(extended, story.version)) SummaryContinued(extended) else null
    }

    private suspend fun saveWithoutVersion(before: AiStory, after: AiStory, exclusionNotice: AiOutbox?): SummaryProgress? {
        val saved = aiStoryPersistencePort.saveChanges(
            StoryArticleChanges(
                stories = listOf(StoryChange(story = after, expectedVersion = before.version)),
                articles = emptyList(),
                outboxes = listOfNotNull(exclusionNotice)
            )
        )

        return if (saved) SummaryEnded(StorySummaryOutcome.CLOSED_WITHOUT_VERSION) else null
    }

    private fun createdNotice(summary: StorySummary, round: SummaryRound): AiOutbox? {
        if (summary.developmentKind != StoryDevelopmentKind.DEVELOPMENT) {
            return null
        }
        val event = StorySummaryCreatedEvent.from(
            summary = summary,
            earliestCollectedAt = checkNotNull(round.earliestCollectedAt) { "초안에 수집 시각이 없습니다: ${summary.storyId.value}" }
        )

        return event.toOutbox(payload = aiOutboxEventSerializer.serialize(event), now = summary.createdAt)
    }

    private fun roundOf(story: AiStory): SummaryRound {
        return checkNotNull(story.round) { "열린 라운드가 없습니다: ${story.storyId.value}" }
    }

    private companion object {
        val log = LoggerFactory.getLogger(SummaryRoundCloser::class.java)
    }
}
