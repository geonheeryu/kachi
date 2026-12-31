package me.rgunny.kachi.ai.application.port.outbound.outbox.model

import java.time.Instant
import java.util.UUID
import me.rgunny.kachi.ai.domain.outbox.AiOutboxEventType
import me.rgunny.kachi.ai.domain.quarantine.StoryQuarantine
import me.rgunny.kachi.ai.domain.quarantine.StoryQuarantineReason
import me.rgunny.kachi.ai.domain.story.AiStory
import me.rgunny.kachi.ai.domain.story.AiStoryArticle

/**
 * story가 격리된 사건.
 */
data class StoryQuarantinedEvent(
    val quarantineId: UUID,
    val storyId: UUID,
    val reason: StoryQuarantineReason,
    val keywords: List<String>,
    /** 격리를 일으킨 기사(기사 한 건으로 좁혀지지 않은 격리면 null). */
    val article: FailedStoryArticle?,
    val pendingArticleCount: Int,
    /** 가장 오래된 미요약 기사가 붙은 시각(미요약 기사가 없으면 null). */
    val oldestPendingAt: Instant?,
    val excludedArticles: List<ExcludedStoryArticle>,
    val quarantinedAt: Instant,
    override val schemaVersion: Int = SCHEMA_VERSION
) : AiOutboxEvent {

    override val type: AiOutboxEventType
        get() = AiOutboxEventType.STORY_QUARANTINED

    /** 격리 기록 id(격리마다 새 값). */
    override val eventKey: String
        get() = quarantineId.toString()

    override val partitionKey: String
        get() = storyId.toString()

    companion object {
        const val SCHEMA_VERSION = 2

        /**
         * 격리 기록과 그 기록이 가리키는 기사로 이벤트를 만드는 함수.
         *
         * [article]은 격리를 일으킨 기사, [excludedArticles]는 격리 전에 제외했고 알리지 않은 기사다.
         */
        fun from(
            quarantine: StoryQuarantine,
            story: AiStory,
            article: AiStoryArticle?,
            excludedArticles: List<AiStoryArticle>
        ): StoryQuarantinedEvent {
            require(quarantine.storyId == story.storyId) {
                "격리 기록과 story가 다릅니다: ${quarantine.storyId.value}, ${story.storyId.value}"
            }
            require(quarantine.isQuarantined) {
                "격리 상태가 아닌 기록으로는 격리 이벤트를 만들 수 없습니다: ${quarantine.status}"
            }
            require(quarantine.articleNewsId == article?.newsId) {
                "격리를 일으킨 기사가 기록과 다릅니다: ${quarantine.articleNewsId}, ${article?.newsId}"
            }
            require(quarantine.excludedNewsIds == excludedArticles.map { it.newsId }) {
                "제외한 기사가 기록과 다릅니다: ${quarantine.excludedNewsIds}"
            }

            return StoryQuarantinedEvent(
                quarantineId = quarantine.id.value,
                storyId = quarantine.storyId.value,
                reason = quarantine.reason,
                keywords = story.keywords.map { it.value },
                article = article?.let { FailedStoryArticle.from(it, quarantine.attempts) },
                pendingArticleCount = story.pendingCount,
                oldestPendingAt = story.oldestPendingAt,
                excludedArticles = excludedArticles.map(ExcludedStoryArticle::from),
                quarantinedAt = quarantine.quarantinedAt
            )
        }
    }
}
