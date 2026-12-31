package me.rgunny.kachi.ai.application.service.story

import java.time.Instant
import java.util.UUID
import me.rgunny.kachi.ai.application.port.outbound.outbox.AiOutboxEventSerializer
import me.rgunny.kachi.ai.application.port.outbound.outbox.model.StoryArticlesExcludedEvent
import me.rgunny.kachi.ai.application.port.outbound.outbox.model.toOutbox
import me.rgunny.kachi.ai.application.port.outbound.story.AiStoryArticlePersistencePort
import me.rgunny.kachi.ai.domain.outbox.AiOutbox
import me.rgunny.kachi.ai.domain.story.AiStory
import org.springframework.stereotype.Component

/**
 * 요약에서 제외한 기사를 알리는 발행 대기 이벤트를 만드는 notifier.
 */
@Component
class ExcludedArticleNotifier(
    private val aiStoryArticlePersistencePort: AiStoryArticlePersistencePort,
    private val aiOutboxEventSerializer: AiOutboxEventSerializer
) {

    /**
     * [newsIds]의 제외를 알리는 이벤트(기사가 없으면 null)를 만드는 함수.
     */
    suspend fun noticeOf(
        story: AiStory,
        newsIds: List<UUID>,
        now: Instant,
        cutSeq: Long = story.lastSeq
    ): AiOutbox? {
        if (newsIds.isEmpty()) {
            return null
        }
        val articles = aiStoryArticlePersistencePort.findByNewsIds(newsIds)
            .filter { it.excludedAutomatically }
            .associateBy { it.newsId }
        if (articles.isEmpty()) {
            return null
        }
        val event = StoryArticlesExcludedEvent.from(
            story = story,
            cutSeq = cutSeq,
            articles = newsIds.mapNotNull(articles::get),
            occurredAt = now
        )

        return event.toOutbox(payload = aiOutboxEventSerializer.serialize(event), now = now)
    }
}
