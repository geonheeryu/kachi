package me.rgunny.kachi.ai.application.service.summary

import java.time.Clock
import java.time.Instant
import java.util.UUID
import kotlinx.coroutines.CancellationException
import me.rgunny.kachi.ai.application.exception.LlmProviderException
import me.rgunny.kachi.ai.application.port.inbound.summary.SummarizeDueStoryUseCase
import me.rgunny.kachi.ai.application.port.inbound.summary.model.StorySummaryOutcome
import me.rgunny.kachi.ai.application.port.inbound.summary.model.SummarizeDueStoryResult
import me.rgunny.kachi.ai.application.port.outbound.story.AiStoryPersistencePort
import me.rgunny.kachi.ai.domain.story.AiStory
import me.rgunny.kachi.ai.domain.story.SummaryClaim
import me.rgunny.kachi.ai.domain.story.SummaryRoundPolicy
import org.slf4j.LoggerFactory
import org.springframework.stereotype.Service

/**
 * 요약할 시각이 된 story 하나를 맡아 라운드를 열고 닫힐 때까지 묶음을 진행하는 유스케이스.
 *
 * 도중에 멈추면 맡은 시한이 지난 뒤 다른 워커가 저장된 초안부터 잇는다.
 */
@Service
class SummarizeDueStoryService(
    private val aiStoryPersistencePort: AiStoryPersistencePort,
    private val writer: ClaimedStoryWriter,
    private val stepRunner: SummaryStepRunner,
    private val roundPolicy: SummaryRoundPolicy,
    private val workerPolicy: SummaryWorkerPolicy,
    private val clock: Clock
) : SummarizeDueStoryUseCase {

    override suspend fun summarizeNext(): SummarizeDueStoryResult? {
        val story = claimNext() ?: return null

        return SummarizeDueStoryResult(storyId = story.storyId, outcome = progress(story))
    }

    /**
     * 요약할 시각이 가장 이른 story를 맡는 함수.
     *
     * 고른 story를 다른 워커가 먼저 맡았으면 다음 story를 고른다.
     */
    private suspend fun claimNext(): AiStory? {
        repeat(MAX_CLAIM_ATTEMPTS) {
            val now = Instant.now(clock)
            val due = aiStoryPersistencePort.findDue(now) ?: return null
            val claimed = due.claimBy(
                claim = SummaryClaim(token = UUID.randomUUID(), expiresAt = now.plus(workerPolicy.claimLease)),
                now = now
            )
            if (aiStoryPersistencePort.update(claimed, due.version)) {
                return claimed
            }
        }

        return null
    }

    /**
     * 라운드가 닫히거나 한 번에 맡을 수 있는 양을 채울 때까지 진행하는 함수.
     */
    private suspend fun progress(claimed: AiStory): StorySummaryOutcome {
        val until = Instant.now(clock).plus(workerPolicy.maxClaimDuration)
        var story = claimed
        var steps = 0

        while (true) {
            val progress = try {
                advance(story)
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                return postpone(story, error)
            }
            when (progress) {
                is SummaryEnded -> return progress.outcome
                is SummaryContinued -> story = progress.story
            }

            steps += 1
            val exhausted = steps >= workerPolicy.maxStepsPerClaim || !Instant.now(clock).isBefore(until)
            // 모두 읽은 라운드를 닫는 일에는 LLM 호출 없음
            if (exhausted && story.round?.finished != true) {
                return yieldStory(story)
            }
        }
    }

    private suspend fun advance(story: AiStory): SummaryProgress {
        return when {
            story.round != null -> stepRunner.run(story)
            story.pendingCount > 0 -> openRound(story)
            else -> SummaryEnded(yieldStory(story))
        }
    }

    private suspend fun openRound(story: AiStory): SummaryProgress {
        return writer.write(story) { current ->
            // 저장을 다시 하는 사이 남은 기사가 모두 분리로 떠난 경우
            if (current.pendingCount == 0) {
                return@write SummaryContinued(current)
            }
            val opened = current.openRound(stepSize = roundPolicy.maxArticlesPerStep, now = Instant.now(clock))

            if (aiStoryPersistencePort.update(opened, current.version)) SummaryContinued(opened) else null
        }
    }

    /**
     * 일시 실패한 story를 뒤로 미루는 함수.
     */
    private suspend fun postpone(story: AiStory, error: Exception): StorySummaryOutcome {
        if (error is LlmProviderException) {
            log.warn(
                "Story summary postponed: storyId={}, failureCode={}, attempts={}",
                story.storyId.value,
                error.failure.code.code,
                story.retryAttempts + 1
            )
        } else {
            log.error("Story summary failed and will be retried: storyId={}", story.storyId.value, error)
        }

        return handBack(story, StorySummaryOutcome.POSTPONED) { it.postpone(workerPolicy.retry, Instant.now(clock)) }
    }

    private suspend fun yieldStory(story: AiStory): StorySummaryOutcome {
        return handBack(story, StorySummaryOutcome.YIELDED) { it.yieldClaim(Instant.now(clock)) }
    }

    private suspend fun handBack(
        story: AiStory,
        outcome: StorySummaryOutcome,
        transition: (AiStory) -> AiStory
    ): StorySummaryOutcome {
        repeat(MAX_CLAIM_ATTEMPTS) {
            val current = aiStoryPersistencePort.findByStoryId(story.storyId)
            if (current == null || current.claim?.token != story.claim?.token) {
                return StorySummaryOutcome.CLAIM_LOST
            }
            if (aiStoryPersistencePort.update(transition(current), current.version)) {
                return outcome
            }
        }
        // 맡은 시한이 지나면 다른 워커가 이어 맡음
        log.warn("Story claim left to expire: storyId={}", story.storyId.value)

        return outcome
    }

    private companion object {
        val log = LoggerFactory.getLogger(SummarizeDueStoryService::class.java)

        /** CAS 경합 재시도 상한. */
        const val MAX_CLAIM_ATTEMPTS = 3
    }
}
