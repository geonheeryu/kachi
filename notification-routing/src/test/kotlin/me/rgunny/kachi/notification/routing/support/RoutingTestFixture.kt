package me.rgunny.kachi.notification.routing.support

import me.rgunny.kachi.ai.contract.AiDevelopmentKind
import me.rgunny.kachi.ai.contract.AiExcludedStoryArticle
import me.rgunny.kachi.ai.contract.AiFailedStoryArticle
import me.rgunny.kachi.ai.contract.AiLlmAttempt
import me.rgunny.kachi.ai.contract.AiStoryArticleExclusionReason
import me.rgunny.kachi.ai.contract.AiStoryArticlesExcludedEvent
import me.rgunny.kachi.ai.contract.AiStoryQuarantineReason
import me.rgunny.kachi.ai.contract.AiStoryQuarantinedEvent
import me.rgunny.kachi.ai.contract.AiSummaryCreatedEvent
import me.rgunny.kachi.ai.contract.AiSummarySentiment
import me.rgunny.kachi.notification.routing.config.NotificationRoutingProperties
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.time.ZoneOffset

/**
 * routing 어댑터 테스트가 공유하는 고정값.
 */
object RoutingTestFixture {
    val NOW: Instant = Instant.parse("2026-06-13T00:00:00Z")
    val CLOCK: Clock = Clock.fixed(NOW, ZoneOffset.UTC)
    const val RECIPIENTS_SEARCH_PATH = "/api/v1/internal/subscriptions/recipients/search"
    const val USERS_PATH = "/api/v1/internal/users"

    fun properties(
        groupId: String = "notification-routing",
        requestTopic: String = "notification.requested",
        autoOffsetReset: String = "earliest",
        summaryCreatedTopic: String = "ai.summary.created",
        storyQuarantinedTopic: String = "ai.story.quarantined",
        storyArticlesExcludedTopic: String = "ai.story.articles-excluded",
        dltTopic: String = "notification.routing.dlt",
        initialBackoff: Duration = Duration.ofSeconds(1),
        maxBackoff: Duration = Duration.ofSeconds(30),
        multiplier: Double = 2.0,
        processingAllowance: Duration = Duration.ofSeconds(153),
        baseUrl: String = "http://localhost:8080",
        token: String = "service-token",
        recipientsSearchPath: String = RECIPIENTS_SEARCH_PATH,
        pageSize: Int = 100,
        usersPath: String = USERS_PATH,
        timeout: Duration = Duration.ofSeconds(3),
        maxInMemorySize: Int = 262144,
    ): NotificationRoutingProperties {
        return NotificationRoutingProperties(
            groupId = groupId,
            requestTopic = requestTopic,
            autoOffsetReset = autoOffsetReset,
            topics = NotificationRoutingProperties.Topics(summaryCreatedTopic, storyQuarantinedTopic, storyArticlesExcludedTopic),
            dlt = NotificationRoutingProperties.Dlt(dltTopic),
            retry = NotificationRoutingProperties.Retry(initialBackoff, maxBackoff, multiplier, processingAllowance),
            userService = NotificationRoutingProperties.UserService(baseUrl, token, recipientsSearchPath, pageSize, usersPath, timeout, maxInMemorySize),
        )
    }

    fun summaryCreatedEvent(
        schemaVersion: Int = AiSummaryCreatedEvent.CURRENT_SCHEMA_VERSION,
        summaryId: String = "summary-1",
        storyId: String = "story-1",
        version: Long = 1,
        keywords: List<String> = listOf("nvidia", "tsmc"),
        title: String = "NVIDIA and TSMC expand partnership",
        content: String = "NVIDIA and TSMC announced a new plant.",
        sourceNewsCount: Int = 3,
    ): AiSummaryCreatedEvent {
        return AiSummaryCreatedEvent(
            schemaVersion = schemaVersion,
            summaryId = summaryId,
            storyId = storyId,
            version = version,
            keywords = keywords,
            developmentKind = AiDevelopmentKind.DEVELOPMENT,
            title = title,
            content = content,
            sentiment = AiSummarySentiment.POSITIVE,
            sourceNewsCount = sourceNewsCount,
            provider = "groq",
            model = "llama",
            promptVersion = "v1",
            earliestCollectedAt = NOW.minusSeconds(600),
            createdAt = NOW,
        )
    }

    fun storyQuarantinedEvent(
        schemaVersion: Int = AiStoryQuarantinedEvent.CURRENT_SCHEMA_VERSION,
        quarantineId: String = "quarantine-1",
        storyId: String = "story-1",
    ): AiStoryQuarantinedEvent {
        return AiStoryQuarantinedEvent(
            schemaVersion = schemaVersion,
            quarantineId = quarantineId,
            storyId = storyId,
            reason = AiStoryQuarantineReason.REPEATED_INPUT_FAILURE,
            keywords = listOf("nvidia", "tsmc"),
            article = AiFailedStoryArticle(
                newsId = "news-4",
                title = "NVIDIA plant delayed",
                source = "NAVER",
                url = "https://news.example.com/4",
                attempts = listOf(AiLlmAttempt(model = "llama", failureCode = "LLM_REQUEST_REJECTED", httpStatus = 400)),
            ),
            pendingArticleCount = 5,
            oldestPendingAt = NOW.minusSeconds(3600),
            excludedArticles = listOf(excludedArticle()),
            quarantinedAt = NOW,
        )
    }

    fun storyArticlesExcludedEvent(
        schemaVersion: Int = AiStoryArticlesExcludedEvent.CURRENT_SCHEMA_VERSION,
        storyId: String = "story-1",
        cutSeq: Long = 7,
        articles: List<AiExcludedStoryArticle> = listOf(excludedArticle()),
    ): AiStoryArticlesExcludedEvent {
        return AiStoryArticlesExcludedEvent(
            schemaVersion = schemaVersion,
            storyId = storyId,
            cutSeq = cutSeq,
            keywords = listOf("nvidia", "tsmc"),
            articles = articles,
            pendingArticleCount = 2,
            occurredAt = NOW,
        )
    }

    fun excludedArticle(
        newsId: String = "news-1",
        title: String = "TSMC earnings",
        attempts: List<AiLlmAttempt> = listOf(AiLlmAttempt(model = "llama", failureCode = "LLM_INVALID_RESPONSE", httpStatus = 200)),
    ): AiExcludedStoryArticle {
        return AiExcludedStoryArticle(
            newsId = newsId,
            title = title,
            source = "GOOGLE",
            url = "https://news.example.com/1",
            reason = AiStoryArticleExclusionReason.INPUT_FAILURE,
            excludedAt = NOW.minusSeconds(120),
            attempts = attempts,
        )
    }

    const val SUMMARY_CREATED_JSON = """
        {
          "schemaVersion": 2,
          "summaryId": "summary-1",
          "storyId": "story-1",
          "version": 1,
          "keywords": ["nvidia", "tsmc"],
          "developmentKind": "DEVELOPMENT",
          "title": "NVIDIA and TSMC expand partnership",
          "content": "NVIDIA and TSMC announced a new plant.",
          "sentiment": "POSITIVE",
          "sourceNewsCount": 3,
          "provider": "groq",
          "model": "llama",
          "promptVersion": "v1",
          "earliestCollectedAt": "2026-06-12T23:50:00Z",
          "createdAt": "2026-06-13T00:00:00Z"
        }
    """

    const val STORY_QUARANTINED_JSON = """
        {
          "schemaVersion": 2,
          "quarantineId": "quarantine-1",
          "storyId": "story-1",
          "reason": "REPEATED_INPUT_FAILURE",
          "keywords": ["nvidia", "tsmc"],
          "article": {
            "newsId": "news-4",
            "title": "NVIDIA plant delayed",
            "source": "NAVER",
            "url": "https://news.example.com/4",
            "attempts": [{"model": "llama", "failureCode": "LLM_REQUEST_REJECTED", "httpStatus": 400}]
          },
          "pendingArticleCount": 5,
          "oldestPendingAt": "2026-06-12T23:00:00Z",
          "excludedArticles": [
            {
              "newsId": "news-1",
              "title": "TSMC earnings",
              "source": "GOOGLE",
              "url": "https://news.example.com/1",
              "reason": "INPUT_FAILURE",
              "excludedAt": "2026-06-12T23:58:00Z",
              "attempts": [{"model": "llama", "failureCode": "LLM_INVALID_RESPONSE", "httpStatus": 200}]
            }
          ],
          "quarantinedAt": "2026-06-13T00:00:00Z"
        }
    """

    const val STORY_ARTICLES_EXCLUDED_JSON = """
        {
          "schemaVersion": 1,
          "storyId": "story-1",
          "cutSeq": 7,
          "keywords": ["nvidia", "tsmc"],
          "articles": [
            {
              "newsId": "news-1",
              "title": "TSMC earnings",
              "source": "GOOGLE",
              "url": "https://news.example.com/1",
              "reason": "INPUT_FAILURE",
              "excludedAt": "2026-06-12T23:58:00Z",
              "attempts": [{"model": "llama", "failureCode": "LLM_INVALID_RESPONSE", "httpStatus": 200}]
            }
          ],
          "pendingArticleCount": 2,
          "occurredAt": "2026-06-13T00:00:00Z"
        }
    """
}
