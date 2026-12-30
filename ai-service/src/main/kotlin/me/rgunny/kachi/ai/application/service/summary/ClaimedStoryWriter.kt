package me.rgunny.kachi.ai.application.service.summary

import java.time.Clock
import java.time.Instant
import kotlinx.coroutines.delay
import me.rgunny.kachi.ai.application.port.inbound.summary.model.StorySummaryOutcome
import me.rgunny.kachi.ai.application.port.outbound.story.AiStoryArticlePersistencePort
import me.rgunny.kachi.ai.application.port.outbound.story.AiStoryPersistencePort
import me.rgunny.kachi.ai.domain.story.AiStory
import me.rgunny.kachi.ai.domain.story.AiStoryArticle
import org.slf4j.LoggerFactory
import org.springframework.stereotype.Component

/**
 * 맡은 story의 전이를 저장하고, 그사이 story가 바뀌었으면 다시 읽어 전이만 다시 쓰는 writer.
 */
@Component
class ClaimedStoryWriter(
    private val aiStoryPersistencePort: AiStoryPersistencePort,
    private val aiStoryArticlePersistencePort: AiStoryArticlePersistencePort,
    private val clock: Clock
) {

    /**
     * [story]에서 계산한 전이를 [attempt]로 저장하는 함수.
     *
     * [attempt]는 받은 상태의 version이 저장된 것과 다르면 null을 돌려준다.
     * 이미 받은 LLM 결과를 잃지 않도록 맡은 시한 안에서는 횟수를 세지 않고 저장만 다시 한다.
     * 다른 워커가 맡았거나 맡은 시한이 지났으면 결과를 버리고 끝낸다.
     * 읽은 라운드가 버려졌거나 묶음 [batch]의 기사가 떠났거나 상태가 바뀌었으면 결과를 버리고 저장된 story에서 잇는다.
     */
    suspend fun write(
        story: AiStory,
        batch: List<AiStoryArticle> = emptyList(),
        attempt: suspend (AiStory) -> SummaryProgress?
    ): SummaryProgress {
        var current = story
        var delayMillis = MIN_DELAY_MILLIS
        while (true) {
            attempt(current)?.let { return it }

            // 쉬는 사이 붙은 기사까지 읽고 바로 저장하도록 읽기 전에 쉼
            delay(delayMillis)
            delayMillis = minOf(delayMillis * 2, MAX_DELAY_MILLIS)
            val stored = aiStoryPersistencePort.findByStoryId(story.storyId)
            val claim = stored?.claim
            if (stored == null || claim == null || claim.token != story.claim?.token) {
                return SummaryEnded(StorySummaryOutcome.CLAIM_LOST)
            }
            if (claim.expired(Instant.now(clock))) {
                log.warn("Story claim expired while saving: storyId={}", story.storyId.value)
                return SummaryEnded(StorySummaryOutcome.CLAIM_EXPIRED)
            }
            if (stored.round?.cursorSeq != story.round?.cursorSeq || !unchanged(batch)) {
                return SummaryContinued(stored)
            }
            current = stored
        }
    }

    private suspend fun unchanged(batch: List<AiStoryArticle>): Boolean {
        if (batch.isEmpty()) {
            return true
        }
        val stored = aiStoryArticlePersistencePort.findByNewsIds(batch.map { it.newsId }).associateBy { it.newsId }

        return batch.all { read ->
            val now = stored[read.newsId]
            now != null && now.storyId == read.storyId && now.seq == read.seq && now.status == read.status
        }
    }

    private companion object {
        val log = LoggerFactory.getLogger(ClaimedStoryWriter::class.java)

        const val MIN_DELAY_MILLIS = 20L
        const val MAX_DELAY_MILLIS = 1_000L
    }
}
