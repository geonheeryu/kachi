package me.rgunny.kachi.ai.adapter.outbound.outbox

import me.rgunny.kachi.ai.application.port.outbound.outbox.AiOutboxEventSerializer
import me.rgunny.kachi.ai.application.port.outbound.outbox.model.AiOutboxEvent
import me.rgunny.kachi.ai.application.port.outbound.outbox.model.ExcludedStoryArticle
import me.rgunny.kachi.ai.application.port.outbound.outbox.model.FailedLlmAttempt
import me.rgunny.kachi.ai.application.port.outbound.outbox.model.FailedStoryArticle
import me.rgunny.kachi.ai.application.port.outbound.outbox.model.StoryArticlesExcludedEvent
import me.rgunny.kachi.ai.application.port.outbound.outbox.model.StoryQuarantinedEvent
import me.rgunny.kachi.ai.application.port.outbound.outbox.model.StorySplitRequestedEvent
import me.rgunny.kachi.ai.application.port.outbound.outbox.model.StorySummaryCreatedEvent
import me.rgunny.kachi.ai.contract.AiDevelopmentKind
import me.rgunny.kachi.ai.contract.AiExcludedStoryArticle
import me.rgunny.kachi.ai.contract.AiFailedStoryArticle
import me.rgunny.kachi.ai.contract.AiLlmAttempt
import me.rgunny.kachi.ai.contract.AiStoryArticleExclusionReason
import me.rgunny.kachi.ai.contract.AiStoryArticlesExcludedEvent
import me.rgunny.kachi.ai.contract.AiStoryQuarantineReason
import me.rgunny.kachi.ai.contract.AiStoryQuarantinedEvent
import me.rgunny.kachi.ai.contract.AiStorySplitRequestedEvent
import me.rgunny.kachi.ai.contract.AiSummaryCreatedEvent
import me.rgunny.kachi.ai.contract.AiSummarySentiment
import me.rgunny.kachi.ai.domain.quarantine.StoryQuarantineReason
import me.rgunny.kachi.ai.domain.story.ArticleExclusionReason
import me.rgunny.kachi.ai.domain.summary.NewsSummarySentiment
import me.rgunny.kachi.ai.domain.summary.StoryDevelopmentKind
import org.springframework.stereotype.Component
import tools.jackson.databind.json.JsonMapper

/**
 * application 이벤트를 계약 객체로 옮긴 뒤 JSON으로 쓰는 serializer.
 */
@Component
class JacksonAiOutboxEventSerializer(
    private val jsonMapper: JsonMapper
) : AiOutboxEventSerializer {

    override fun serialize(event: AiOutboxEvent): String {
        val contract: Any = when (event) {
            is StorySummaryCreatedEvent -> toContract(event)
            is StorySplitRequestedEvent -> toContract(event)
            is StoryQuarantinedEvent -> toContract(event)
            is StoryArticlesExcludedEvent -> toContract(event)
        }

        return jsonMapper.writeValueAsString(contract)
    }

    private fun toContract(event: StorySummaryCreatedEvent): AiSummaryCreatedEvent {
        return AiSummaryCreatedEvent(
            schemaVersion = event.schemaVersion,
            summaryId = event.summaryId.toString(),
            storyId = event.storyId.toString(),
            version = event.version,
            keywords = event.keywords,
            developmentKind = toContract(event.developmentKind),
            title = event.title,
            content = event.content,
            sentiment = toContract(event.sentiment),
            sourceNewsCount = event.sourceNewsCount,
            provider = event.provider,
            model = event.model,
            promptVersion = event.promptVersion,
            earliestCollectedAt = event.earliestCollectedAt,
            createdAt = event.createdAt
        )
    }

    private fun toContract(event: StorySplitRequestedEvent): AiStorySplitRequestedEvent {
        return AiStorySplitRequestedEvent(
            schemaVersion = event.schemaVersion,
            requestId = event.eventKey,
            storyId = event.storyId.toString(),
            newsIds = event.newsIds.map { it.toString() },
            requestedAt = event.requestedAt
        )
    }

    private fun toContract(event: StoryQuarantinedEvent): AiStoryQuarantinedEvent {
        return AiStoryQuarantinedEvent(
            schemaVersion = event.schemaVersion,
            quarantineId = event.quarantineId.toString(),
            storyId = event.storyId.toString(),
            reason = toContract(event.reason),
            keywords = event.keywords,
            article = event.article?.let(::toContract),
            pendingArticleCount = event.pendingArticleCount,
            oldestPendingAt = event.oldestPendingAt,
            excludedArticles = event.excludedArticles.map(::toContract),
            quarantinedAt = event.quarantinedAt
        )
    }

    private fun toContract(event: StoryArticlesExcludedEvent): AiStoryArticlesExcludedEvent {
        return AiStoryArticlesExcludedEvent(
            schemaVersion = event.schemaVersion,
            storyId = event.storyId.toString(),
            cutSeq = event.cutSeq,
            keywords = event.keywords,
            articles = event.articles.map(::toContract),
            pendingArticleCount = event.pendingArticleCount,
            occurredAt = event.occurredAt
        )
    }

    private fun toContract(article: FailedStoryArticle): AiFailedStoryArticle {
        return AiFailedStoryArticle(
            newsId = article.newsId.toString(),
            title = article.title,
            source = article.source,
            url = article.url,
            attempts = article.attempts.map(::toContract)
        )
    }

    private fun toContract(article: ExcludedStoryArticle): AiExcludedStoryArticle {
        return AiExcludedStoryArticle(
            newsId = article.newsId.toString(),
            title = article.title,
            source = article.source,
            url = article.url,
            reason = toContract(article.reason),
            excludedAt = article.excludedAt,
            attempts = article.attempts.map(::toContract)
        )
    }

    private fun toContract(attempt: FailedLlmAttempt): AiLlmAttempt {
        return AiLlmAttempt(
            model = attempt.model,
            failureCode = attempt.failureCode,
            httpStatus = attempt.httpStatus
        )
    }

    private fun toContract(reason: StoryQuarantineReason): AiStoryQuarantineReason {
        return when (reason) {
            StoryQuarantineReason.REPEATED_INPUT_FAILURE -> AiStoryQuarantineReason.REPEATED_INPUT_FAILURE
            StoryQuarantineReason.ROUND_INCONSISTENT -> AiStoryQuarantineReason.ROUND_INCONSISTENT
        }
    }

    private fun toContract(reason: ArticleExclusionReason): AiStoryArticleExclusionReason {
        return when (reason) {
            ArticleExclusionReason.INPUT_FAILURE -> AiStoryArticleExclusionReason.INPUT_FAILURE
            ArticleExclusionReason.INVALID_DRAFT -> AiStoryArticleExclusionReason.INVALID_DRAFT
            ArticleExclusionReason.MANUAL -> error("관리자가 뺀 기사는 알리지 않습니다")
        }
    }

    private fun toContract(kind: StoryDevelopmentKind): AiDevelopmentKind {
        return when (kind) {
            StoryDevelopmentKind.NEW_STORY -> AiDevelopmentKind.NEW_STORY
            StoryDevelopmentKind.DEVELOPMENT -> AiDevelopmentKind.DEVELOPMENT
            StoryDevelopmentKind.NO_CHANGE -> AiDevelopmentKind.NO_CHANGE
        }
    }

    private fun toContract(sentiment: NewsSummarySentiment): AiSummarySentiment {
        return when (sentiment) {
            NewsSummarySentiment.POSITIVE -> AiSummarySentiment.POSITIVE
            NewsSummarySentiment.NEUTRAL -> AiSummarySentiment.NEUTRAL
            NewsSummarySentiment.NEGATIVE -> AiSummarySentiment.NEGATIVE
            NewsSummarySentiment.UNKNOWN -> AiSummarySentiment.UNKNOWN
        }
    }
}
