package me.rgunny.kachi.ai.application.service.summary

import java.time.Instant
import me.rgunny.kachi.ai.application.port.inbound.summary.model.StorySummaryOutcome
import me.rgunny.kachi.ai.application.port.outbound.outbox.AiOutboxEventSerializer
import me.rgunny.kachi.ai.application.port.outbound.outbox.model.StoryQuarantinedEvent
import me.rgunny.kachi.ai.application.port.outbound.outbox.model.toOutbox
import me.rgunny.kachi.ai.application.port.outbound.quarantine.StoryQuarantinePersistencePort
import me.rgunny.kachi.ai.application.port.outbound.story.AiStoryArticlePersistencePort
import me.rgunny.kachi.ai.application.port.outbound.summary.StorySummaryMetricsPort
import me.rgunny.kachi.ai.application.port.outbound.summary.model.DraftDiscardReason
import me.rgunny.kachi.ai.domain.llm.LlmAttempt
import me.rgunny.kachi.ai.domain.quarantine.StoryQuarantine
import me.rgunny.kachi.ai.domain.story.AiStory
import me.rgunny.kachi.ai.domain.story.AiStoryArticle
import org.slf4j.LoggerFactory
import org.springframework.stereotype.Component

/**
 * 맡은 story를 격리하고 그 기록과 알림을 함께 저장하는 component.
 */
@Component
class StoryQuarantiner(
    private val storyQuarantinePersistencePort: StoryQuarantinePersistencePort,
    private val aiStoryArticlePersistencePort: AiStoryArticlePersistencePort,
    private val aiOutboxEventSerializer: AiOutboxEventSerializer,
    private val metrics: StorySummaryMetricsPort
) {

    /**
     * 기사 [article]의 입력 탓 실패로 [story]를 격리하는 함수(story가 그사이 바뀌었으면 null).
     */
    suspend fun ofInputFailure(
        story: AiStory,
        article: AiStoryArticle,
        attempts: List<LlmAttempt>,
        now: Instant
    ): SummaryProgress? {
        val quarantine = StoryQuarantine.ofInputFailure(
            storyId = story.storyId,
            articleNewsId = article.newsId,
            attempts = attempts,
            excludedNewsIds = story.unnotifiedExclusions,
            quarantinedAt = now
        )

        return save(story, quarantine, article)
    }

    /**
     * 라운드의 기사 수가 거듭 어긋난 [story]를 격리하는 함수(story가 그사이 바뀌었으면 null).
     */
    suspend fun ofInconsistentRound(story: AiStory, now: Instant): SummaryProgress? {
        val quarantine = StoryQuarantine.ofInconsistentRound(
            storyId = story.storyId,
            excludedNewsIds = story.unnotifiedExclusions,
            quarantinedAt = now
        )

        return save(story, quarantine, article = null)
    }

    private suspend fun save(story: AiStory, quarantine: StoryQuarantine, article: AiStoryArticle?): SummaryProgress? {
        val now = quarantine.quarantinedAt
        val excluded = aiStoryArticlePersistencePort.findByNewsIds(quarantine.excludedNewsIds).associateBy { it.newsId }
        // LLM을 부르는 사이 관리자가 제외한 기사를 되돌린 경우
        if (!excluded.values.all { it.excludedAutomatically }) {
            return null
        }
        val remaining = aiStoryArticlePersistencePort.measurePending(story.storyId, story.summarizedThroughSeq)
        val quarantined = story.quarantine(remaining = remaining, now = now)
        val event = StoryQuarantinedEvent.from(
            quarantine = quarantine,
            story = quarantined,
            article = article,
            excludedArticles = quarantine.excludedNewsIds.map(excluded::getValue)
        )
        val saved = storyQuarantinePersistencePort.saveQuarantined(
            quarantine = quarantine,
            story = quarantined,
            expectedStoryVersion = story.version,
            outbox = event.toOutbox(payload = aiOutboxEventSerializer.serialize(event), now = now)
        )
        if (!saved) {
            return null
        }
        if (story.drafted) {
            metrics.recordDiscardedDraft(DraftDiscardReason.STORY_QUARANTINED)
        }
        log.error(
            "Story quarantined: storyId={}, reason={}, articleNewsId={}, excluded={}, pending={}",
            story.storyId.value,
            quarantine.reason,
            quarantine.articleNewsId,
            quarantine.excludedNewsIds.size,
            quarantined.pendingCount
        )

        return SummaryEnded(StorySummaryOutcome.QUARANTINED)
    }

    private companion object {
        val log = LoggerFactory.getLogger(StoryQuarantiner::class.java)
    }
}
