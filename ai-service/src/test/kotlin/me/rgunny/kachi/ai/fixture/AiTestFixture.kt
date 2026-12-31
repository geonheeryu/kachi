package me.rgunny.kachi.ai.fixture

import me.rgunny.kachi.ai.adapter.outbound.lock.InMemoryExecutionLockAdapter
import me.rgunny.kachi.ai.application.port.outbound.lock.ExecutionLockPort
import me.rgunny.kachi.ai.application.exception.LlmProviderException
import me.rgunny.kachi.ai.application.port.outbound.llm.model.LlmGenerationMetadata
import me.rgunny.kachi.ai.application.port.outbound.llm.model.StorySummaryArticle
import me.rgunny.kachi.ai.application.service.outbox.AiOutboxRelayPolicy
import me.rgunny.kachi.ai.application.service.summary.SummaryWorkerPolicy
import me.rgunny.kachi.ai.config.AiEventsProperties
import me.rgunny.kachi.ai.config.AiOutboxRelayProperties
import me.rgunny.kachi.ai.config.AiOutboxRetryProperties
import me.rgunny.kachi.ai.config.LlmCircuitBreakerProperties
import me.rgunny.kachi.ai.adapter.outbound.llm.LlmCooldownSettings
import me.rgunny.kachi.ai.application.port.outbound.llm.model.LlmModelStatus
import me.rgunny.kachi.ai.application.port.outbound.llm.model.LlmHold
import me.rgunny.kachi.ai.application.port.outbound.llm.model.LlmProbeResult
import me.rgunny.kachi.ai.adapter.outbound.llm.LlmHoldSettings
import me.rgunny.kachi.ai.config.LlmProperties
import me.rgunny.kachi.ai.config.ArticleExclusionProperties
import me.rgunny.kachi.ai.config.StoryEventConsumerProperties
import me.rgunny.kachi.ai.config.StorySummaryProperties
import me.rgunny.kachi.ai.config.SummaryWorkerProperties
import me.rgunny.kachi.ai.config.SummaryWorkerRetryProperties
import me.rgunny.kachi.ai.domain.keyword.AiKeyword
import me.rgunny.kachi.ai.domain.keyword.ExpandedKeyword
import me.rgunny.kachi.ai.domain.keyword.KeywordExpansion
import me.rgunny.kachi.ai.domain.llm.LlmAttempt
import me.rgunny.kachi.ai.domain.outbox.AiOutboxClaim
import me.rgunny.kachi.ai.domain.outbox.AiOutboxId
import me.rgunny.kachi.ai.domain.outbox.AiOutboxStatus
import me.rgunny.kachi.ai.domain.llm.LlmFailure
import me.rgunny.kachi.ai.domain.llm.LlmFailureCode
import me.rgunny.kachi.ai.domain.llm.LlmBilling
import me.rgunny.kachi.ai.domain.llm.LlmInputBudget
import me.rgunny.kachi.ai.domain.llm.LlmModel
import me.rgunny.kachi.ai.domain.llm.LlmProvider
import me.rgunny.kachi.ai.domain.llm.LlmUse
import me.rgunny.kachi.ai.domain.llm.KeywordExpansionPrompt
import me.rgunny.kachi.ai.domain.llm.PromptVersion
import me.rgunny.kachi.ai.domain.llm.StorySummaryPrompt
import me.rgunny.kachi.ai.domain.llm.TokenUsage
import me.rgunny.kachi.ai.domain.outbox.AiOutbox
import me.rgunny.kachi.ai.domain.outbox.AiOutboxEventType
import me.rgunny.kachi.ai.domain.outbox.AiOutboxRetryPolicy
import me.rgunny.kachi.ai.domain.run.AiFailureReason
import me.rgunny.kachi.ai.domain.run.AiRun
import me.rgunny.kachi.ai.domain.run.AiRunTargetType
import me.rgunny.kachi.ai.domain.story.AiStory
import me.rgunny.kachi.ai.domain.story.AiStoryArticle
import me.rgunny.kachi.ai.domain.story.ArticleExclusion
import me.rgunny.kachi.ai.domain.story.ArticleExclusionReason
import me.rgunny.kachi.ai.domain.story.PendingArticles
import me.rgunny.kachi.ai.domain.story.StoryId
import me.rgunny.kachi.ai.domain.story.StorySnapshot
import me.rgunny.kachi.ai.domain.story.SummaryDraft
import me.rgunny.kachi.ai.domain.story.SummaryClaim
import me.rgunny.kachi.ai.domain.story.SummaryRetryPolicy
import me.rgunny.kachi.ai.domain.story.SummaryRoundPolicy
import me.rgunny.kachi.ai.domain.story.SummarySchedulePolicy
import me.rgunny.kachi.ai.domain.story.SummaryStep
import me.rgunny.kachi.ai.domain.summary.NewsSummarySentiment
import me.rgunny.kachi.ai.domain.summary.StoryDevelopmentKind
import me.rgunny.kachi.ai.domain.summary.StorySummary
import me.rgunny.kachi.ai.domain.quarantine.StoryQuarantine
import me.rgunny.kachi.ai.application.port.inbound.backlog.model.StoryBacklog
import me.rgunny.kachi.ai.application.port.inbound.outbox.model.AiOutboxBacklog
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.time.ZoneOffset
import java.util.UUID

/**
 * ai-service 테스트가 공유하는 고정값과 도메인 픽스처.
 */
object AiTestFixture {
    val NOW: Instant = Instant.parse("2026-06-03T00:00:00Z")
    val CLOCK: Clock = Clock.fixed(NOW, ZoneOffset.UTC)

    /**
     * 이 인스턴스 안에서만 유효한 실행 lock을 만든다.
     */
    fun executionLock(): ExecutionLockPort = InMemoryExecutionLockAdapter(CLOCK)

    /** 후보로 쓰는 모델 상수. */
    val LLM_MODEL: LlmModel = LlmModel.GROQ_QWEN3_27B
    val DEFAULT_HOLD_REPROBE_AFTER: Duration = Duration.ofHours(1)
    val PROVIDER: LlmProvider = LLM_MODEL.provider

    /** 응답이 보고한 모델 이름([REQUESTED_MODEL]과 달라도 되는 값). */
    const val MODEL: String = "test-model"

    /** 요청에 실은 모델 code. */
    val REQUESTED_MODEL: String = LLM_MODEL.code
    val STORY_SUMMARY_PROMPT_VERSION: PromptVersion = StorySummaryPrompt.version
    val KEYWORD_EXPANSION_PROMPT_VERSION: PromptVersion = KeywordExpansionPrompt.version
    val TOKEN_USAGE: TokenUsage = TokenUsage(inputTokens = 10, outputTokens = 20)

    val NEWS_ID: UUID = UUID.fromString("018f0000-0000-7000-8000-000000000001")
    val STORY_ID: StoryId = StoryId.of(UUID.fromString("018f0000-0000-7000-8000-0000000000aa"))
    val OTHER_STORY_ID: StoryId = StoryId.of(UUID.fromString("018f0000-0000-7000-8000-0000000000bb"))

    const val OUTBOX_EVENT_KEY: String = "018f0000-0000-7000-8000-000000000009"
    const val OUTBOX_PAYLOAD: String = """{"schemaVersion":1,"keyword":"NVIDIA"}"""
    const val RELAY_PUBLISHER_ID: String = "relay-test"

    fun keyword(value: String = "NVIDIA"): AiKeyword {
        return AiKeyword.of(value)
    }

    fun outbox(
        eventType: AiOutboxEventType = AiOutboxEventType.SUMMARY_CREATED,
        eventKey: String = OUTBOX_EVENT_KEY,
        partitionKey: String = "NVIDIA",
        payload: String = OUTBOX_PAYLOAD,
        now: Instant = NOW
    ): AiOutbox {
        return AiOutbox.create(
            eventType = eventType,
            eventKey = eventKey,
            partitionKey = partitionKey,
            payload = payload,
            now = now
        )
    }

    /**
     * 저장소에 있던 것처럼 상태·재시도 횟수·소유권을 지정해 복원한 outbox.
     *
     * 기본값은 [outbox]와 같은 PENDING 행이다.
     * 발행 중이거나 실패가 쌓인 행([outbox]로는 만들 수 없는 상태)도 만든다.
     */
    fun restoredOutbox(
        id: AiOutboxId = AiOutboxId.newId(),
        eventType: AiOutboxEventType = AiOutboxEventType.SUMMARY_CREATED,
        eventKey: String = OUTBOX_EVENT_KEY,
        partitionKey: String = "NVIDIA",
        payload: String = OUTBOX_PAYLOAD,
        status: AiOutboxStatus = AiOutboxStatus.PENDING,
        retryCount: Int = 0,
        nextRetryAt: Instant = NOW,
        lastError: String? = null,
        publishedAt: Instant? = null,
        claim: AiOutboxClaim? = null,
        createdAt: Instant = NOW,
        updatedAt: Instant = createdAt
    ): AiOutbox {
        return AiOutbox.restore(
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
     * 재시도 정책을 만든다.
     *
     * [jitterRatio] 기본값은 0이다(분산이 있으면 다음 차례 시각을 단언할 수 없음).
     */
    fun retryPolicy(
        baseDelay: Duration = Duration.ofSeconds(1),
        maxDelay: Duration = Duration.ofMinutes(1),
        multiplier: Double = 2.0,
        jitterRatio: Double = 0.0
    ): AiOutboxRetryPolicy {
        return AiOutboxRetryPolicy(
            baseDelay = baseDelay,
            maxDelay = maxDelay,
            multiplier = multiplier,
            jitterRatio = jitterRatio
        )
    }

    fun relayPolicy(
        batchSize: Int = 10,
        publisherId: String = RELAY_PUBLISHER_ID,
        retryPolicy: AiOutboxRetryPolicy = retryPolicy(),
        publishingVisibilityTimeout: Duration = Duration.ofSeconds(60)
    ): AiOutboxRelayPolicy {
        return AiOutboxRelayPolicy(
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
        retry: AiOutboxRetryProperties = retryProperties()
    ): AiOutboxRelayProperties {
        return AiOutboxRelayProperties(
            enabled = enabled,
            publisherId = publisherId,
            fixedDelay = fixedDelay,
            initialDelay = initialDelay,
            batchSize = batchSize,
            publishingVisibilityTimeout = publishingVisibilityTimeout,
            retry = retry
        )
    }

    const val EVENT_TOPIC_SUMMARY_CREATED: String = "ai.summary.created"
    const val EVENT_TOPIC_STORY_SPLIT_REQUESTED: String = "ai.story.split-requested"
    const val EVENT_TOPIC_STORY_QUARANTINED: String = "ai.story.quarantined"
    const val EVENT_TOPIC_STORY_ARTICLE_ATTACHED: String = "story.article.attached"
    const val EVENT_TOPIC_STORY_ARTICLES_EXCLUDED: String = "ai.story.articles-excluded"
    const val EVENT_TOPIC_STORY_MERGED: String = "story.merged"
    const val EVENT_TOPIC_STORY_SPLIT: String = "story.split"
    const val EVENT_TOPIC_STORY_SPLIT_REJECTED: String = "story.split-rejected"
    const val SPLIT_REQUEST_ID: String = "split:018f0000-0000-7000-8000-0000000000aa:1"

    fun eventsProperties(
        enabled: Boolean = true,
        summaryCreatedTopic: String = EVENT_TOPIC_SUMMARY_CREATED,
        storySplitRequestedTopic: String = EVENT_TOPIC_STORY_SPLIT_REQUESTED,
        storyQuarantinedTopic: String = EVENT_TOPIC_STORY_QUARANTINED,
        storyArticlesExcludedTopic: String = EVENT_TOPIC_STORY_ARTICLES_EXCLUDED
    ): AiEventsProperties {
        return AiEventsProperties(
            enabled = enabled,
            topics = AiEventsProperties.Topics(
                summaryCreated = summaryCreatedTopic,
                storySplitRequested = storySplitRequestedTopic,
                storyQuarantined = storyQuarantinedTopic,
                storyArticlesExcluded = storyArticlesExcludedTopic
            )
        )
    }

    fun retryProperties(
        baseDelay: Duration = Duration.ofSeconds(1),
        maxDelay: Duration = Duration.ofMinutes(1),
        multiplier: Double = 2.0
    ): AiOutboxRetryProperties {
        return AiOutboxRetryProperties(
            baseDelay = baseDelay,
            maxDelay = maxDelay,
            multiplier = multiplier
        )
    }

    fun keywordExpansion(
        keyword: AiKeyword = keyword(),
        expandedKeywords: List<String> = listOf("AI 반도체", "GPU"),
        provider: LlmProvider = PROVIDER,
        model: String = MODEL,
        requestedModel: String = REQUESTED_MODEL,
        createdAt: Instant = NOW
    ): KeywordExpansion {
        return KeywordExpansion.create(
            keyword = keyword,
            expandedKeywords = expandedKeywords.map(ExpandedKeyword::of),
            provider = provider,
            model = model,
            requestedModel = requestedModel,
            promptVersion = KEYWORD_EXPANSION_PROMPT_VERSION,
            createdAt = createdAt
        )
    }

    fun storySummaryArticle(title: String = "NVIDIA news"): StorySummaryArticle {
        return StorySummaryArticle(
            source = "GOOGLE",
            title = title,
            excerpt = "NVIDIA 발췌문",
            publishedAt = NOW.minus(Duration.ofDays(1))
        )
    }

    fun storySummaryMetadata(): LlmGenerationMetadata {
        return LlmGenerationMetadata(
            provider = PROVIDER,
            requestedModel = REQUESTED_MODEL,
            model = MODEL,
            promptVersion = STORY_SUMMARY_PROMPT_VERSION,
            tokenUsage = TOKEN_USAGE
        )
    }

    fun keywordExpansionMetadata(): LlmGenerationMetadata {
        return LlmGenerationMetadata(
            provider = PROVIDER,
            requestedModel = REQUESTED_MODEL,
            model = MODEL,
            promptVersion = KEYWORD_EXPANSION_PROMPT_VERSION,
            tokenUsage = TOKEN_USAGE
        )
    }

    fun completedRun(
        targetType: AiRunTargetType,
        requestedKeywords: Int,
        succeededCount: Int = requestedKeywords,
        failureCount: Int = 0,
        failureReason: AiFailureReason? = null,
        startedAt: Instant = NOW,
        finishedAt: Instant = NOW.plusSeconds(5)
    ): AiRun {
        return AiRun.start(
            targetType = targetType,
            requestedKeywords = requestedKeywords,
            startedAt = startedAt
        ).complete(
            succeededCount = succeededCount,
            failureCount = failureCount,
            failureReason = failureReason,
            provider = null,
            model = null,
            promptVersion = null,
            finishedAt = finishedAt
        )
    }

    /**
     * 분류된 LLM 실패를 만든다.
     */
    fun llmFailure(
        code: LlmFailureCode,
        statusCode: Int? = null,
        retryAfterMillis: Long? = null
    ): LlmFailure {
        return LlmFailure(
            code = code,
            model = LLM_MODEL,
            message = "test ${code.name} failure",
            statusCode = statusCode,
            retryAfterMillis = retryAfterMillis
        )
    }

    fun llmProviderException(code: LlmFailureCode): LlmProviderException {
        return LlmProviderException(llmFailure(code))
    }

    /**
     * 후보 여럿을 거친 뒤의 실패를 만든다.
     *
     * 대표 실패는 마지막 시도이고 [codes]가 호출 순서다.
     */
    fun llmProviderException(vararg codes: LlmFailureCode): LlmProviderException {
        require(codes.isNotEmpty())
        val attempts = codes.map { llmFailure(it) }

        return LlmProviderException(failure = attempts.last(), attempts = attempts)
    }

    fun holdSettings(reprobeAfter: Duration = DEFAULT_HOLD_REPROBE_AFTER): LlmHoldSettings {
        return LlmHoldSettings(reprobeAfter = reprobeAfter)
    }

    fun llmModelStatus(
        model: LlmModel = LLM_MODEL,
        billing: LlmBilling = LlmBilling.FREE_TIER,
        circuitBreakerState: String = "CLOSED",
        cooldownUntil: Instant? = null,
        hold: LlmHold? = null
    ): LlmModelStatus {
        return LlmModelStatus(
            model = model,
            billing = billing,
            circuitBreakerState = circuitBreakerState,
            cooldownUntil = cooldownUntil,
            hold = hold,
            failureRate = 50f,
            slowCallRate = -1f,
            bufferedCalls = 4,
            successfulCalls = 2,
            failedCalls = 2,
            notPermittedCalls = 3
        )
    }

    fun llmProbeResult(
        model: LlmModel = LLM_MODEL,
        billing: LlmBilling = LlmBilling.FREE_TIER,
        latency: Duration = Duration.ofMillis(1234)
    ): LlmProbeResult {
        return LlmProbeResult(
            model = model,
            billing = billing,
            metadata = keywordExpansionMetadata(),
            latency = latency,
            expandedKeywords = listOf(ExpandedKeyword.of("AI 반도체"), ExpandedKeyword.of("GPU"))
        )
    }

    /**
     * 429 응답 실패를 만든다.
     *
     * [retryAfterMillis]가 null이면 Retry-After 헤더가 없는 응답이다.
     */
    fun rateLimitedException(retryAfterMillis: Long?): LlmProviderException {
        return LlmProviderException(
            llmFailure(
                code = LlmFailureCode.LLM_RATE_LIMITED,
                statusCode = 429,
                retryAfterMillis = retryAfterMillis
            )
        )
    }

    fun circuitBreakerProperties(
        slidingWindowSize: Int = 6,
        minimumNumberOfCalls: Int = 3,
        slowCallRateThreshold: Float = 80f
    ): LlmCircuitBreakerProperties {
        return LlmCircuitBreakerProperties(
            slidingWindowSize = slidingWindowSize,
            minimumNumberOfCalls = minimumNumberOfCalls,
            failureRateThreshold = 50f,
            slowCallRateThreshold = slowCallRateThreshold,
            waitDurationInOpenState = Duration.ofSeconds(60),
            permittedNumberOfCallsInHalfOpenState = 2
        )
    }

    fun providerProperties(
        billing: LlmBilling = LlmBilling.FREE_TIER,
        apiKey: String = "test-key",
        baseUrl: String = "https://llm.example.com/v1",
        connectTimeout: Duration = Duration.ofSeconds(2)
    ): LlmProperties.ProviderProperties {
        return LlmProperties.ProviderProperties(
            baseUrl = baseUrl,
            apiKey = apiKey,
            billing = billing,
            connectTimeout = connectTimeout
        )
    }

    fun modelProperties(
        timeout: Duration = Duration.ofSeconds(10),
        slowAfter: Duration = Duration.ofSeconds(8),
        inputBudget: LlmInputBudget = inputBudget()
    ): LlmProperties.ModelProperties {
        return LlmProperties.ModelProperties(
            timeout = timeout,
            slowAfter = slowAfter,
            maxInputTokens = inputBudget.maxInputTokens,
            tokensPerCharMin = inputBudget.tokensPerCharMin,
            tokensPerCharMax = inputBudget.tokensPerCharMax
        )
    }

    /**
     * 글자 하나를 token 하나로 어림하는 입력 예산을 만드는 함수.
     *
     * 하한은 stub 응답의 적은 token 수를 잘린 입력으로 보지 않게 낮다.
     */
    fun inputBudget(
        maxInputTokens: Int = 8_192,
        tokensPerCharMin: Double = 0.001,
        tokensPerCharMax: Double = 1.0
    ): LlmInputBudget {
        return LlmInputBudget(
            maxInputTokens = maxInputTokens,
            tokensPerCharMin = tokensPerCharMin,
            tokensPerCharMax = tokensPerCharMax
        )
    }

    /**
     * 클라우드 둘을 후보로 두고 Ollama는 정의만 있는 설정을 만든다.
     */
    fun llmProperties(
        providers: Map<LlmProvider, LlmProperties.ProviderProperties> = mapOf(
            LlmProvider.GROQ to providerProperties(),
            LlmProvider.MISTRAL to providerProperties(),
            LlmProvider.OLLAMA to providerProperties(billing = LlmBilling.SELF_HOSTED, apiKey = "")
        ),
        models: Map<LlmModel, LlmProperties.ModelProperties> = mapOf(
            LlmModel.GROQ_QWEN3_27B to modelProperties(),
            LlmModel.MISTRAL_SMALL_2603 to modelProperties(timeout = Duration.ofSeconds(20), slowAfter = Duration.ofSeconds(15)),
            LlmModel.OLLAMA_QWEN3_9B to modelProperties(timeout = Duration.ofSeconds(150), slowAfter = Duration.ofSeconds(120))
        ),
        uses: Map<LlmUse, LlmProperties.UseProperties> = mapOf(
            LlmUse.STORY_SUMMARY to LlmProperties.UseProperties(listOf(LlmModel.GROQ_QWEN3_27B, LlmModel.MISTRAL_SMALL_2603)),
            LlmUse.KEYWORD_EXPANSION to LlmProperties.UseProperties(listOf(LlmModel.MISTRAL_SMALL_2603))
        )
    ): LlmProperties {
        return LlmProperties(
            providers = providers,
            models = models,
            uses = uses,
            guard = LlmProperties.GuardProperties(
                circuitBreaker = circuitBreakerProperties(),
                cooldown = LlmCooldownSettings(default = Duration.ofSeconds(60), max = Duration.ofMinutes(10)),
                hold = holdSettings()
            )
        )
    }

    /** 한 묶음에 넣을 기사 수의 상한. */
    const val STEP_SIZE: Int = 20

    /** 묶음 20건, 연속 실패 3회에 제외, 라운드당 제외 3건, 연속 재시작 3회에 격리. */
    val ROUND_POLICY: SummaryRoundPolicy = SummaryRoundPolicy(
        maxArticlesPerStep = STEP_SIZE,
        singleFailureThreshold = 3,
        maxExclusionsPerRound = 3,
        maxConsecutiveRestarts = 3
    )

    /** 요약 예정 시각을 정하는 정책. */
    val SCHEDULE: SummarySchedulePolicy = SummarySchedulePolicy(
        minNewArticles = 3,
        minInterval = Duration.ofMinutes(30),
        maxWait = Duration.ofMinutes(60),
        firstMaxWait = Duration.ofMinutes(10)
    )

    /** 맡은 시한 5분, 한 번에 5분과 묶음 20개까지, 재시도 간격 1분에서 10분까지. */
    val WORKER_POLICY: SummaryWorkerPolicy = SummaryWorkerPolicy(
        claimLease = Duration.ofMinutes(5),
        maxClaimDuration = Duration.ofMinutes(5),
        maxStepsPerClaim = 20,
        retry = SummaryRetryPolicy(baseDelay = Duration.ofMinutes(1), maxDelay = Duration.ofMinutes(10))
    )

    val CLAIM_TOKEN: UUID = UUID.fromString("018f0000-0000-7000-8000-0000000000c1")

    fun summaryClaim(token: UUID = CLAIM_TOKEN, expiresAt: Instant = NOW.plus(WORKER_POLICY.claimLease)): SummaryClaim {
        return SummaryClaim(token = token, expiresAt = expiresAt)
    }

    fun storySummaryProperties(
        maxArticlesPerLlmCall: Int = STEP_SIZE,
        worker: SummaryWorkerProperties = summaryWorkerProperties()
    ): StorySummaryProperties {
        return StorySummaryProperties(
            minNewArticles = 3,
            minInterval = Duration.ofMinutes(30),
            firstMaxWait = Duration.ofMinutes(10),
            maxWait = Duration.ofMinutes(60),
            maxArticlesPerLlmCall = maxArticlesPerLlmCall,
            exclusion = ArticleExclusionProperties(singleFailureThreshold = 2, maxPerRound = 4),
            maxConsecutiveRestarts = 5,
            worker = worker
        )
    }

    fun summaryWorkerProperties(
        concurrency: Int = 2,
        claimLease: Duration = Duration.ofMinutes(3),
        maxClaimDuration: Duration = Duration.ofMinutes(4),
        shutdownGrace: Duration = Duration.ofSeconds(20)
    ): SummaryWorkerProperties {
        return SummaryWorkerProperties(
            enabled = true,
            pollDelay = Duration.ofSeconds(5),
            initialDelay = Duration.ofSeconds(15),
            concurrency = concurrency,
            claimLease = claimLease,
            maxClaimDuration = maxClaimDuration,
            maxStepsPerClaim = 7,
            shutdownGrace = shutdownGrace,
            retry = SummaryWorkerRetryProperties(baseDelay = Duration.ofMinutes(1), maxDelay = Duration.ofMinutes(10))
        )
    }

    fun storySnapshot(
        sourceVersion: Long = 1,
        keywords: List<String> = listOf("NVIDIA"),
        articleCount: Int = 1
    ): StorySnapshot {
        return StorySnapshot(
            sourceVersion = sourceVersion,
            keywords = keywords.map(AiKeyword::of),
            articleCount = articleCount
        )
    }

    /**
     * 미요약 기사 하나가 붙은 story를 만드는 함수.
     */
    fun aiStory(
        storyId: StoryId = STORY_ID,
        keywords: List<String> = listOf("NVIDIA"),
        articleCount: Int = 1,
        attachedAt: Instant = NOW,
        now: Instant = NOW
    ): AiStory {
        val snapshot = storySnapshot(keywords = keywords, articleCount = articleCount)

        return AiStory.open(storyId = storyId, snapshot = snapshot, now = now)
            .accept(snapshot = snapshot, attachedAt = attachedAt, schedule = SCHEDULE, now = now)
    }

    /** story 이벤트를 읽는 topic 넷. */
    fun consumerTopics(
        storyArticleAttached: String = EVENT_TOPIC_STORY_ARTICLE_ATTACHED,
        storySplit: String = EVENT_TOPIC_STORY_SPLIT,
        storySplitRejected: String = EVENT_TOPIC_STORY_SPLIT_REJECTED
    ): StoryEventConsumerProperties.Topics {
        return StoryEventConsumerProperties.Topics(
            storyArticleAttached = storyArticleAttached,
            storyMerged = EVENT_TOPIC_STORY_MERGED,
            storySplit = storySplit,
            storySplitRejected = storySplitRejected
        )
    }

    fun storyArticle(
        newsId: UUID = NEWS_ID,
        storyId: StoryId = STORY_ID,
        seq: Long = 1,
        title: String = "NVIDIA news",
        attachedAt: Instant = NOW,
        collectedAt: Instant = attachedAt.minusSeconds(60)
    ): AiStoryArticle {
        return AiStoryArticle.create(
            newsId = newsId,
            storyId = storyId,
            seq = seq,
            source = "GOOGLE",
            title = title,
            excerpt = "$title excerpt",
            url = "https://news.example.com/nvidia",
            publishedAt = attachedAt.minusSeconds(600),
            collectedAt = collectedAt,
            attachedAt = attachedAt
        )
    }

    fun summaryDraft(content: String = "story 요약 본문"): SummaryDraft {
        return SummaryDraft(
            title = "story 요약",
            content = content,
            sentiment = NewsSummarySentiment.NEUTRAL,
            provider = PROVIDER,
            model = MODEL,
            requestedModel = REQUESTED_MODEL,
            promptVersion = STORY_SUMMARY_PROMPT_VERSION
        )
    }

    fun summaryStep(
        throughSeq: Long,
        articleCount: Int = 1,
        kind: StoryDevelopmentKind = StoryDevelopmentKind.DEVELOPMENT,
        earliestCollectedAt: Instant = NOW,
        draft: SummaryDraft = summaryDraft(),
        afterSeq: Long = throughSeq - articleCount
    ): SummaryStep {
        return SummaryStep(
            afterSeq = afterSeq,
            throughSeq = throughSeq,
            articleCount = articleCount,
            earliestCollectedAt = earliestCollectedAt,
            kind = kind,
            draft = draft,
            tokenUsage = TOKEN_USAGE
        )
    }

    /**
     * 붙은 기사를 모두 묶음 하나로 요약해 라운드를 닫은 story를 만드는 함수.
     */
    fun summarized(story: AiStory, now: Instant = NOW): AiStory {
        return story.openRound(stepSize = STEP_SIZE, now = now)
            .applyStep(summaryStep(throughSeq = story.lastSeq, afterSeq = story.summarizedThroughSeq), now)
            .closeRound(remaining = PendingArticles.NONE, schedule = SCHEDULE, now = now)
    }

    /**
     * 미요약 기사를 그대로 두고 [story]를 격리한 상태를 만드는 함수.
     */
    fun quarantined(story: AiStory, now: Instant = NOW): AiStory {
        return story.quarantine(PendingArticles(count = story.pendingCount, oldestAttachedAt = story.oldestPendingAt), now)
    }

    fun storySummary(
        storyId: StoryId = STORY_ID,
        version: Long = 1,
        keywords: List<String> = listOf("NVIDIA"),
        fromSeq: Long = 1,
        throughSeq: Long = fromSeq,
        newArticleCount: Int = 1,
        sourceNewsCount: Int = newArticleCount,
        content: String = "story 요약 본문",
        developmentKind: StoryDevelopmentKind = StoryDevelopmentKind.DEVELOPMENT,
        createdAt: Instant = NOW
    ): StorySummary {
        return StorySummary.create(
            storyId = storyId,
            version = version,
            keywords = keywords.map(AiKeyword::of),
            fromSeq = fromSeq,
            throughSeq = throughSeq,
            newArticleCount = newArticleCount,
            sourceNewsCount = sourceNewsCount,
            title = "story 요약 v$version",
            content = content,
            sentiment = NewsSummarySentiment.NEUTRAL,
            developmentKind = developmentKind,
            provider = PROVIDER,
            model = MODEL,
            requestedModel = REQUESTED_MODEL,
            promptVersion = STORY_SUMMARY_PROMPT_VERSION,
            tokenUsage = TOKEN_USAGE,
            createdAt = createdAt
        )
    }

    fun llmAttempt(failureCode: LlmFailureCode = LlmFailureCode.LLM_INVALID_RESPONSE): LlmAttempt {
        return LlmAttempt(
            model = LlmModel.OLLAMA_QWEN3_9B.qualifiedCode,
            failureCode = failureCode,
            httpStatus = 200,
            responseExcerpt = "응답 앞부분"
        )
    }

    fun articleExclusion(excludedAt: Instant = NOW): ArticleExclusion {
        return ArticleExclusion(
            reason = ArticleExclusionReason.INPUT_FAILURE,
            excludedAt = excludedAt,
            attempts = listOf(llmAttempt())
        )
    }

    /**
     * 기사 [articleNewsId]의 입력 탓 실패로 격리한 기록을 만드는 함수.
     */
    fun storyQuarantine(
        storyId: StoryId = STORY_ID,
        articleNewsId: UUID = NEWS_ID,
        excludedNewsIds: List<UUID> = emptyList(),
        quarantinedAt: Instant = NOW
    ): StoryQuarantine {
        return StoryQuarantine.ofInputFailure(
            storyId = storyId,
            articleNewsId = articleNewsId,
            attempts = listOf(llmAttempt()),
            excludedNewsIds = excludedNewsIds,
            quarantinedAt = quarantinedAt
        )
    }

    /**
     * 기다리는 것이 하나도 없는 측정값을 만드는 함수.
     */
    fun storyBacklog(
        measuredAt: Instant = NOW,
        oldestDueSince: Instant? = null,
        oldestPendingAt: Instant? = null,
        quarantinedCount: Int = 0,
        oldestQuarantinedAt: Instant? = null,
        quarantinedPendingCount: Int = 0,
        splitPendingCount: Int = 0,
        oldestSplitRequestedAt: Instant? = null,
        unreviewedExclusionCount: Int = 0,
        oldestUnreviewedExclusionAt: Instant? = null
    ): StoryBacklog {
        return StoryBacklog(
            measuredAt = measuredAt,
            oldestDueSince = oldestDueSince,
            oldestPendingAt = oldestPendingAt,
            quarantinedCount = quarantinedCount,
            oldestQuarantinedAt = oldestQuarantinedAt,
            quarantinedPendingCount = quarantinedPendingCount,
            splitPendingCount = splitPendingCount,
            oldestSplitRequestedAt = oldestSplitRequestedAt,
            unreviewedExclusionCount = unreviewedExclusionCount,
            oldestUnreviewedExclusionAt = oldestUnreviewedExclusionAt
        )
    }

    /**
     * 밀린 행이 없는 측정값을 만드는 함수.
     */
    fun outboxBacklog(
        measuredAt: Instant = NOW,
        oldestPendingAt: Instant? = null,
        deadCount: Long = 0
    ): AiOutboxBacklog {
        return AiOutboxBacklog(
            measuredAt = measuredAt,
            oldestPendingAt = oldestPendingAt,
            deadCount = deadCount
        )
    }
}
