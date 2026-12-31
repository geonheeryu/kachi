package me.rgunny.kachi.story.application.service.split

import java.time.Instant
import me.rgunny.kachi.story.application.port.outbound.candidateindex.CandidateIndexPort
import me.rgunny.kachi.story.application.port.outbound.candidateindex.model.IndexedArticle
import me.rgunny.kachi.story.application.port.outbound.outbox.StoryOutboxEventSerializer
import me.rgunny.kachi.story.application.port.outbound.outbox.model.StorySplitEvent
import me.rgunny.kachi.story.application.port.outbound.outbox.model.toOutbox
import me.rgunny.kachi.story.application.port.outbound.story.StoryReorganizePersistencePort
import me.rgunny.kachi.story.application.port.outbound.story.model.ReorganizeOutcome
import me.rgunny.kachi.story.domain.Story
import me.rgunny.kachi.story.domain.StoryArticle
import me.rgunny.kachi.story.domain.outbox.StoryOutbox
import org.slf4j.LoggerFactory
import org.springframework.stereotype.Component

/**
 * 전이를 마친 분리를 저장하고 옮긴 기사의 색인을 새 story로 바꾸는 분리 실행기.
 */
@Component
class StorySplitWriter(
    private val reorganizePersistencePort: StoryReorganizePersistencePort,
    private val candidateIndexPort: CandidateIndexPort,
    private val eventSerializer: StoryOutboxEventSerializer
) {

    /**
     * 두 story, 기사 소속, 분리 이벤트와 [extraOutboxes]를 함께 쓰고 옮긴 기사를 다시 색인하는 함수([requestId]는 요청 없이 나누면 null).
     */
    suspend fun write(
        original: Story,
        expectedVersion: Long,
        newStory: Story,
        moved: List<StoryArticle>,
        extraOutboxes: List<StoryOutbox>,
        requestId: String?,
        now: Instant
    ): ReorganizeOutcome {
        val movedNewsIds = moved.map { it.newsId }
        val event = StorySplitEvent.from(original, newStory, movedNewsIds, now)
        val outcome = reorganizePersistencePort.split(
            original = original,
            expectedVersion = expectedVersion,
            newStory = newStory,
            movedNewsIds = movedNewsIds,
            outboxes = listOf(event.toOutbox(payload = eventSerializer.serialize(event), now = now)) + extraOutboxes,
            requestId = requestId
        )
        if (outcome != ReorganizeOutcome.REORGANIZED) {
            return outcome
        }

        reindexMoved(moved)
        logSplit(original, newStory, moved.size, requestId)

        return outcome
    }

    private suspend fun reindexMoved(moved: List<StoryArticle>) {
        runCatching { candidateIndexPort.upsert(moved.map(IndexedArticle::from)) }
            .onFailure { error ->
                log.warn(
                    "Failed to reindex articles of split story: newStoryId={}, articleCount={}",
                    moved.first().storyId.value,
                    moved.size,
                    error
                )
            }
    }

    private fun logSplit(original: Story, newStory: Story, movedCount: Int, requestId: String?) {
        log.info(
            "Story split: storyId={}, newStoryId={}, movedCount={}, remainingCount={}, requestId={}",
            original.id.value,
            newStory.id.value,
            movedCount,
            original.articleCount,
            requestId
        )
    }

    private companion object {
        val log = LoggerFactory.getLogger(StorySplitWriter::class.java)
    }
}
