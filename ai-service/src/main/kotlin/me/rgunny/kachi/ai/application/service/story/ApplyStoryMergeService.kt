package me.rgunny.kachi.ai.application.service.story

import java.time.Clock
import java.time.Instant
import me.rgunny.kachi.ai.application.exception.StoryMergeCycleException
import me.rgunny.kachi.ai.application.exception.StoryRecordConflictException
import me.rgunny.kachi.ai.application.port.inbound.story.ApplyStoryMergeUseCase
import me.rgunny.kachi.ai.application.port.inbound.story.model.ApplyStoryMergeCommand
import me.rgunny.kachi.ai.application.port.inbound.story.model.ApplyStoryMergeResult
import me.rgunny.kachi.ai.application.port.outbound.quarantine.StoryQuarantinePersistencePort
import me.rgunny.kachi.ai.application.port.outbound.story.AiStoryArticlePersistencePort
import me.rgunny.kachi.ai.application.port.outbound.story.AiStoryPersistencePort
import me.rgunny.kachi.ai.application.port.outbound.story.model.StoryArticleChange
import me.rgunny.kachi.ai.application.port.outbound.story.model.StoryChange
import me.rgunny.kachi.ai.application.port.outbound.story.model.StoryMerge
import me.rgunny.kachi.ai.application.port.outbound.summary.StorySummaryMetricsPort
import me.rgunny.kachi.ai.application.port.outbound.summary.model.DraftDiscardReason
import me.rgunny.kachi.ai.domain.story.AiStory
import me.rgunny.kachi.ai.domain.story.StoryId
import me.rgunny.kachi.ai.domain.story.StorySnapshot
import me.rgunny.kachi.ai.domain.story.SummarySchedulePolicy
import org.slf4j.LoggerFactory
import org.springframework.stereotype.Service

/**
 * story 병합 이벤트를 받아 흡수된 story의 미요약 기사를 흡수한 story로 옮기고 병합 뒤의 상태를 반영하는 유스케이스.
 */
@Service
class ApplyStoryMergeService(
    private val aiStoryPersistencePort: AiStoryPersistencePort,
    private val aiStoryArticlePersistencePort: AiStoryArticlePersistencePort,
    private val storyQuarantinePersistencePort: StoryQuarantinePersistencePort,
    private val mergedStoryResolver: MergedStoryResolver,
    private val excludedArticleNotifier: ExcludedArticleNotifier,
    private val metrics: StorySummaryMetricsPort,
    private val schedule: SummarySchedulePolicy,
    private val clock: Clock
) : ApplyStoryMergeUseCase {

    override suspend fun apply(command: ApplyStoryMergeCommand): ApplyStoryMergeResult {
        repeat(MAX_CAS_ATTEMPTS) {
            val now = Instant.now(clock)

            // 1. 이미 반영한 병합이면 끝낸다.
            val absorbed = aiStoryPersistencePort.findByStoryId(command.mergedStoryId)
            if (absorbed?.merged == true) {
                return ApplyStoryMergeResult(replayed = true, movedPendingCount = 0)
            }

            // 2. 흡수 체인의 끝에서 실제 목적지를 찾는다.
            val absorbing = resolveAbsorbing(command, now)
            val snapshot = command.snapshot.takeIf { absorbing.storyId == command.storyId }

            // 3. 병합을 반영한다. 경합에서 지면 다시 읽는다.
            val applied = if (absorbed == null) {
                trackMerged(command.mergedStoryId, absorbing, snapshot, now)
            } else {
                merge(absorbed, absorbing, snapshot, now)
            }
            if (!applied) {
                return@repeat
            }

            if (absorbed?.drafted == true) {
                metrics.recordDiscardedDraft(DraftDiscardReason.STORY_MERGED)
            }
            val moved = absorbed?.pendingCount ?: 0
            log.info(
                "Story merge applied: mergedStoryId={}, storyId={}, movedPending={}, tracked={}",
                command.mergedStoryId.value,
                absorbing.storyId.value,
                moved,
                absorbed != null
            )

            return ApplyStoryMergeResult(replayed = false, movedPendingCount = moved)
        }

        throw StoryRecordConflictException(storyId = command.storyId, attempts = MAX_CAS_ATTEMPTS)
    }

    /**
     * 흡수한 story의 흡수 체인을 끝까지 따라가 목적지 story를 찾는 함수.
     *
     * 흡수한 story를 처음 보면 스냅샷으로 연다.
     */
    private suspend fun resolveAbsorbing(command: ApplyStoryMergeCommand, now: Instant): AiStory {
        val absorbing = mergedStoryResolver.resolve(command.storyId)
            ?: aiStoryPersistencePort.save(
                AiStory.open(storyId = command.storyId, snapshot = command.snapshot, now = now)
            )
        if (absorbing.storyId == command.mergedStoryId) {
            throw StoryMergeCycleException(command.mergedStoryId)
        }

        return absorbing
    }

    /**
     * 흡수된 story의 기사를 옮기고, 그 story의 격리 기록과 알리지 않은 제외 기사를 함께 정리하는 함수.
     *
     * 흡수된 story는 라운드를 다시 열지 않아 제외한 기사를 알릴 다른 시점이 없다.
     */
    private suspend fun merge(
        absorbed: AiStory,
        absorbing: AiStory,
        snapshot: StorySnapshot?,
        now: Instant
    ): Boolean {
        val quarantine = if (absorbed.quarantined) storyQuarantinePersistencePort.findLatest(absorbed.storyId) else null
        // 두 조회 사이에 격리가 닫히거나 새로 생긴 경우
        if (quarantine?.quarantinedAt != absorbed.quarantinedAt) {
            return false
        }
        val closed = absorbed.mergeInto(target = absorbing.storyId, now = now)
        val firstSplitPendingSeq = absorbing.lastSeqAfterPendingOf(absorbed) + 1
        val splitPendings = aiStoryArticlePersistencePort.findSplitPending(absorbed.storyId)
            .mapIndexed { index, article ->
                StoryArticleChange(
                    before = article,
                    after = article.moveByMerge(absorbing.storyId, firstSplitPendingSeq + index)
                )
            }

        return aiStoryPersistencePort.merge(
            StoryMerge(
                absorbed = StoryChange(story = closed, expectedVersion = absorbed.version),
                absorbing = StoryChange(
                    story = absorbing.absorb(
                        absorbed = absorbed,
                        splitPendingCount = splitPendings.size,
                        snapshot = snapshot,
                        schedule = schedule,
                        now = now
                    ),
                    expectedVersion = absorbing.version
                ),
                seqOffset = absorbing.seqOffsetOf(absorbed),
                splitPendings = splitPendings,
                closedQuarantine = quarantine?.closeByMerge(now),
                exclusionNotice = excludedArticleNotifier.noticeOf(closed, absorbed.unnotifiedExclusions, now)
            )
        )
    }

    /**
     * 처음 보는 story의 흡수를 늦게 올 기사를 위해 자리표시로 남기는 함수.
     *
     * 자리표시가 재전달을 거르는 표지라 흡수한 story의 갱신 뒤에 쓴다.
     */
    private suspend fun trackMerged(
        mergedStoryId: StoryId,
        absorbing: AiStory,
        snapshot: StorySnapshot?,
        now: Instant
    ): Boolean {
        val placeholder = AiStory.trackMerged(storyId = mergedStoryId, mergedInto = absorbing.storyId, now = now)
        val updated = aiStoryPersistencePort.update(
            story = absorbing.absorb(
                absorbed = placeholder,
                splitPendingCount = 0,
                snapshot = snapshot,
                schedule = schedule,
                now = now
            ),
            expectedVersion = absorbing.version
        )
        if (updated) {
            aiStoryPersistencePort.save(placeholder)
        }

        return updated
    }

    private companion object {
        val log = LoggerFactory.getLogger(ApplyStoryMergeService::class.java)

        /** CAS 경합 재시도 상한. */
        const val MAX_CAS_ATTEMPTS = 3
    }
}
