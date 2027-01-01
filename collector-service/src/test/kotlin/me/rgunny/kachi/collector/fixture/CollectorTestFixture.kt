package me.rgunny.kachi.collector.fixture

import me.rgunny.kachi.collector.adapter.outbound.lock.InMemoryExecutionLockAdapter
import me.rgunny.kachi.collector.adapter.outbound.news.finnhub.FinnhubNewsSettings
import me.rgunny.kachi.collector.application.port.inbound.collection.model.CollectionRunResult
import me.rgunny.kachi.collector.application.port.inbound.collection.model.ProviderRunResult
import me.rgunny.kachi.collector.application.port.inbound.outbox.model.CollectorOutboxBacklog
import me.rgunny.kachi.collector.application.port.outbound.lock.ExecutionLockPort
import me.rgunny.kachi.collector.application.port.outbound.news.model.CollectedArticle
import me.rgunny.kachi.collector.application.port.outbound.outbox.model.NewsCollectedEvent
import me.rgunny.kachi.collector.application.service.outbox.CollectorOutboxRelayPolicy
import me.rgunny.kachi.collector.config.CollectorEventsProperties
import me.rgunny.kachi.collector.config.CollectorOutboxRelayProperties
import me.rgunny.kachi.collector.config.CollectorOutboxRetryProperties
import me.rgunny.kachi.collector.config.FinnhubNewsProperties
import me.rgunny.kachi.collector.config.NaverNewsProperties
import me.rgunny.kachi.collector.domain.CollectedKeyword
import me.rgunny.kachi.collector.domain.CollectionRunId
import me.rgunny.kachi.collector.domain.CollectionRunStatus
import me.rgunny.kachi.collector.domain.CollectionTargetType
import me.rgunny.kachi.collector.domain.News
import me.rgunny.kachi.collector.domain.NewsExcerpt
import me.rgunny.kachi.collector.domain.NewsLanguage
import me.rgunny.kachi.collector.domain.NewsSource
import me.rgunny.kachi.collector.domain.NewsTitle
import me.rgunny.kachi.collector.domain.NewsUrl
import me.rgunny.kachi.collector.domain.outbox.CollectorOutbox
import me.rgunny.kachi.collector.domain.outbox.CollectorOutboxClaim
import me.rgunny.kachi.collector.domain.outbox.CollectorOutboxEventType
import me.rgunny.kachi.collector.domain.outbox.CollectorOutboxId
import me.rgunny.kachi.collector.domain.outbox.CollectorOutboxRetryPolicy
import me.rgunny.kachi.collector.domain.outbox.CollectorOutboxStatus
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.time.ZoneOffset

/**
 * collector-service 테스트가 공유하는 고정 시간과 도메인 픽스처.
 */
object CollectorTestFixture {
    val NOW: Instant = Instant.parse("2026-05-30T00:00:00Z")
    val CLOCK: Clock = Clock.fixed(NOW, ZoneOffset.UTC)

    /**
     * 이 인스턴스 안에서만 유효한 실행 lock을 만드는 함수.
     */
    fun executionLock(): ExecutionLockPort = InMemoryExecutionLockAdapter(CLOCK)

    const val OUTBOX_EVENT_KEY: String = "018f0000-0000-7000-8000-000000000009"
    const val OUTBOX_PAYLOAD: String = """{"schemaVersion":1,"newsId":"018f0000-0000-7000-8000-000000000009"}"""
    const val RELAY_PUBLISHER_ID: String = "relay-test"
    const val EVENT_TOPIC_NEWS_COLLECTED: String = "collector.news.collected"

    fun naverNewsProperties(
        clientSecret: String = "client-secret",
        requestInterval: Duration = Duration.ofMillis(100),
        excludedPressCodes: List<String> = listOf("077", "091")
    ): NaverNewsProperties {
        return NaverNewsProperties(
            enabled = true,
            baseUrl = "https://openapi.naver.com",
            newsSearchPath = "/v1/search/news.json",
            clientId = "client-id",
            clientSecret = clientSecret,
            display = 100,
            start = 1,
            sort = "date",
            requestInterval = requestInterval,
            maxRequestsPerRun = 31,
            connectTimeout = Duration.ofSeconds(2),
            responseTimeout = Duration.ofSeconds(5),
            readTimeout = Duration.ofSeconds(5),
            writeTimeout = Duration.ofSeconds(5),
            maxInMemorySize = 512 * 1024,
            excludedPressCodes = excludedPressCodes
        )
    }

    fun finnhubNewsProperties(apiKey: String = "api-key"): FinnhubNewsProperties {
        return FinnhubNewsProperties(
            enabled = true,
            baseUrl = "https://finnhub.io",
            companyNewsPath = "/api/v1/company-news",
            apiKey = apiKey,
            lookbackDays = 7,
            connectTimeout = Duration.ofSeconds(2),
            responseTimeout = Duration.ofSeconds(5),
            readTimeout = Duration.ofSeconds(5),
            writeTimeout = Duration.ofSeconds(5),
            maxInMemorySize = 512 * 1024
        )
    }

    fun finnhubNewsSettings(apiKey: String): FinnhubNewsSettings {
        return FinnhubNewsSettings(companyNewsPath = "/api/v1/company-news", apiKey = apiKey, lookbackDays = 7)
    }

    fun news(
        source: NewsSource = NewsSource.NAVER,
        title: String = "NVIDIA 실적 발표",
        excerpt: String = "엔비디아가 2분기 실적을 발표했다",
        url: String = "https://kachi.com/news/1",
        language: String = "ko",
        publishedAt: Instant = NOW.minus(Duration.ofHours(1)),
        collectedAt: Instant = NOW,
        keywords: List<String> = listOf("NVIDIA")
    ): News {
        return News.create(
            source = source,
            title = NewsTitle.of(title),
            excerpt = NewsExcerpt.of(excerpt),
            url = NewsUrl.of(url),
            language = NewsLanguage.of(language),
            publishedAt = publishedAt,
            collectedAt = collectedAt,
            matchedKeywords = keywords.map(CollectedKeyword::of)
        )
    }

    fun collectedArticle(source: NewsSource = NewsSource.NAVER): CollectedArticle {
        return CollectedArticle(
            source = source,
            title = "NVIDIA 실적 발표",
            excerpt = "엔비디아가 2분기 실적을 발표했다",
            url = "https://kachi.com/news/1",
            language = "ko",
            publishedAt = NOW
        )
    }

    fun newsCollectedEvent(news: News = news()): NewsCollectedEvent {
        return NewsCollectedEvent.from(news)
    }

    fun collectionRunResult(
        status: CollectionRunStatus = CollectionRunStatus.SUCCEEDED,
        providerResults: List<ProviderRunResult> = emptyList()
    ): CollectionRunResult {
        return CollectionRunResult(
            id = CollectionRunId.newId(),
            targetType = CollectionTargetType.NEWS,
            status = status,
            startedAt = NOW,
            finishedAt = NOW,
            requestedKeywords = 1,
            collectedCount = providerResults.sumOf { it.savedCount },
            duplicateCount = providerResults.sumOf { it.duplicateCount },
            failureCount = 0,
            failureReason = null,
            providerResults = providerResults
        )
    }

    fun providerRunResult(
        source: NewsSource = NewsSource.NAVER,
        fetchedCount: Int = 0,
        savedCount: Int = 0,
        duplicateCount: Int = 0
    ): ProviderRunResult {
        return ProviderRunResult(
            source = source,
            fetchedCount = fetchedCount,
            savedCount = savedCount,
            duplicateCount = duplicateCount
        )
    }

    fun outbox(
        eventType: CollectorOutboxEventType = CollectorOutboxEventType.NEWS_COLLECTED,
        eventKey: String = OUTBOX_EVENT_KEY,
        partitionKey: String = OUTBOX_EVENT_KEY,
        payload: String = OUTBOX_PAYLOAD,
        now: Instant = NOW
    ): CollectorOutbox {
        return CollectorOutbox.create(
            eventType = eventType,
            eventKey = eventKey,
            partitionKey = partitionKey,
            payload = payload,
            now = now
        )
    }

    /**
     * 저장소에 있던 것처럼 상태·재시도 횟수·소유권을 지정해 outbox를 복원하는 함수.
     */
    fun restoredOutbox(
        id: CollectorOutboxId = CollectorOutboxId.newId(),
        eventType: CollectorOutboxEventType = CollectorOutboxEventType.NEWS_COLLECTED,
        eventKey: String = OUTBOX_EVENT_KEY,
        partitionKey: String = OUTBOX_EVENT_KEY,
        payload: String = OUTBOX_PAYLOAD,
        status: CollectorOutboxStatus = CollectorOutboxStatus.PENDING,
        retryCount: Int = 0,
        nextRetryAt: Instant = NOW,
        lastError: String? = null,
        publishedAt: Instant? = null,
        claim: CollectorOutboxClaim? = null,
        createdAt: Instant = NOW,
        updatedAt: Instant = createdAt
    ): CollectorOutbox {
        return CollectorOutbox.restore(
            id = id,
            eventType = eventType,
            eventKey = eventKey,
            partitionKey = partitionKey,
            payload = payload,
            status = status,
            retryCount = retryCount,
            nextRetryAt = nextRetryAt,
            lastError = lastError,
            publishedAt = publishedAt,
            claim = claim,
            createdAt = createdAt,
            updatedAt = updatedAt
        )
    }

    /**
     * 기본으로 분산을 끈 재시도 정책을 만드는 함수.
     */
    fun retryPolicy(
        baseDelay: Duration = Duration.ofSeconds(1),
        maxDelay: Duration = Duration.ofMinutes(1),
        multiplier: Double = 2.0,
        jitterRatio: Double = 0.0
    ): CollectorOutboxRetryPolicy {
        return CollectorOutboxRetryPolicy(
            baseDelay = baseDelay,
            maxDelay = maxDelay,
            multiplier = multiplier,
            jitterRatio = jitterRatio
        )
    }

    fun relayPolicy(
        batchSize: Int = 10,
        publisherId: String = RELAY_PUBLISHER_ID,
        retryPolicy: CollectorOutboxRetryPolicy = retryPolicy(),
        publishingVisibilityTimeout: Duration = Duration.ofSeconds(60)
    ): CollectorOutboxRelayPolicy {
        return CollectorOutboxRelayPolicy(
            batchSize = batchSize,
            publisherId = publisherId,
            retryPolicy = retryPolicy,
            publishingVisibilityTimeout = publishingVisibilityTimeout
        )
    }

    fun relayProperties(
        enabled: Boolean = true,
        publisherId: String = RELAY_PUBLISHER_ID,
        fixedDelay: Duration = Duration.ofSeconds(5),
        initialDelay: Duration = Duration.ofSeconds(15),
        batchSize: Int = 50,
        publishingVisibilityTimeout: Duration = Duration.ofSeconds(60),
        retry: CollectorOutboxRetryProperties = retryProperties()
    ): CollectorOutboxRelayProperties {
        return CollectorOutboxRelayProperties(
            enabled = enabled,
            publisherId = publisherId,
            fixedDelay = fixedDelay,
            initialDelay = initialDelay,
            batchSize = batchSize,
            publishingVisibilityTimeout = publishingVisibilityTimeout,
            retry = retry
        )
    }

    fun retryProperties(
        baseDelay: Duration = Duration.ofSeconds(1),
        maxDelay: Duration = Duration.ofMinutes(1),
        multiplier: Double = 2.0
    ): CollectorOutboxRetryProperties {
        return CollectorOutboxRetryProperties(
            baseDelay = baseDelay,
            maxDelay = maxDelay,
            multiplier = multiplier
        )
    }

    fun eventsProperties(
        enabled: Boolean = true,
        newsCollectedTopic: String = EVENT_TOPIC_NEWS_COLLECTED,
        retention: Duration = Duration.ofDays(30)
    ): CollectorEventsProperties {
        return CollectorEventsProperties(
            enabled = enabled,
            topics = CollectorEventsProperties.Topics(newsCollected = newsCollectedTopic),
            retention = retention
        )
    }

    /**
     * 밀린 행이 없는 측정값을 만드는 함수.
     */
    fun outboxBacklog(
        measuredAt: Instant = NOW,
        oldestPendingAt: Instant? = null,
        deadCount: Long = 0
    ): CollectorOutboxBacklog {
        return CollectorOutboxBacklog(
            measuredAt = measuredAt,
            oldestPendingAt = oldestPendingAt,
            deadCount = deadCount
        )
    }
}
