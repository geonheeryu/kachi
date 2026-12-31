package me.rgunny.kachi.ai.application.port.outbound.outbox.model

import java.time.Instant
import java.util.UUID
import me.rgunny.kachi.ai.domain.outbox.AiOutboxEventType
import me.rgunny.kachi.ai.domain.story.AiStory
import me.rgunny.kachi.ai.domain.story.AiStoryArticle

/**
 * story에서 요약하지 못한 기사를 제외한 사건.
 */
data class StoryArticlesExcludedEvent(
    val storyId: UUID,
    /** 제외를 알린 라운드의 끝(라운드 밖에서 알리면 story의 마지막 일련번호). */
    val cutSeq: Long,
    val keywords: List<String>,
    val articles: List<ExcludedStoryArticle>,
    val pendingArticleCount: Int,
    val occurredAt: Instant,
    override val schemaVersion: Int = SCHEMA_VERSION
) : AiOutboxEvent {

    init {
        require(articles.isNotEmpty()) { "제외를 알릴 기사는 하나 이상이어야 합니다" }
    }

    override val type: AiOutboxEventType
        get() = AiOutboxEventType.STORY_ARTICLES_EXCLUDED

    /** 알리지 않은 제외 기사를 비울 때마다 새 값(비운 뒤의 제외는 더 큰 일련번호에서 나온다). */
    override val eventKey: String
        get() = "excluded:$storyId:$cutSeq"

    override val partitionKey: String
        get() = storyId.toString()

    companion object {
        const val SCHEMA_VERSION = 1

        /**
         * 제외 기사를 비운 뒤의 [story]와 그 기사 [articles]로 이벤트를 만드는 함수.
         */
        fun from(
            story: AiStory,
            cutSeq: Long,
            articles: List<AiStoryArticle>,
            occurredAt: Instant
        ): StoryArticlesExcludedEvent {
            return StoryArticlesExcludedEvent(
                storyId = story.storyId.value,
                cutSeq = cutSeq,
                keywords = story.keywords.map { it.value },
                articles = articles.map(ExcludedStoryArticle::from),
                pendingArticleCount = story.pendingCount,
                occurredAt = occurredAt
            )
        }
    }
}
