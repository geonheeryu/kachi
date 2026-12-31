package me.rgunny.kachi.ai.application.service.summary

import java.time.Duration
import java.util.UUID
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import me.rgunny.kachi.ai.application.port.inbound.article.model.ExcludeStoryArticleCommand
import me.rgunny.kachi.ai.application.port.inbound.article.model.RestoreStoryArticleCommand
import me.rgunny.kachi.ai.application.port.inbound.summary.model.StorySummaryOutcome
import me.rgunny.kachi.ai.application.port.outbound.outbox.model.StoryArticlesExcludedEvent
import me.rgunny.kachi.ai.application.port.outbound.outbox.model.StoryQuarantinedEvent
import me.rgunny.kachi.ai.application.port.outbound.outbox.model.StorySplitRequestedEvent
import me.rgunny.kachi.ai.application.port.outbound.outbox.model.StorySummaryCreatedEvent
import me.rgunny.kachi.ai.application.port.outbound.summary.model.DraftDiscardReason
import me.rgunny.kachi.ai.application.service.article.ExcludeStoryArticleService
import me.rgunny.kachi.ai.application.service.article.RestoreStoryArticleService
import me.rgunny.kachi.ai.application.service.article.StoryArticleFinder
import me.rgunny.kachi.ai.application.service.story.ExcludedArticleNotifier
import me.rgunny.kachi.ai.application.service.story.MergedStoryResolver
import me.rgunny.kachi.ai.domain.llm.LlmFailureCode
import me.rgunny.kachi.ai.domain.quarantine.StoryQuarantineReason
import me.rgunny.kachi.ai.domain.story.AiStory
import me.rgunny.kachi.ai.domain.story.AiStoryArticle
import me.rgunny.kachi.ai.domain.story.AiStoryArticleStatus
import me.rgunny.kachi.ai.domain.story.ArticleExclusionReason
import me.rgunny.kachi.ai.domain.story.PendingArticles
import me.rgunny.kachi.ai.domain.story.SplitRejectionReason
import me.rgunny.kachi.ai.domain.story.StoryId
import me.rgunny.kachi.ai.domain.summary.StoryDevelopmentKind
import me.rgunny.kachi.ai.fake.FakeAiOutboxEventSerializer
import me.rgunny.kachi.ai.fake.FakeLlmProviderPort
import me.rgunny.kachi.ai.fake.FakeStoryQuarantinePersistencePort
import me.rgunny.kachi.ai.fake.InMemoryStoryStore
import me.rgunny.kachi.ai.fake.RecordingStorySummaryMetrics
import me.rgunny.kachi.ai.fixture.AiTestFixture
import me.rgunny.kachi.ai.support.MutableClock
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.ValueSource

@DisplayName("SummarizeDueStoryService")
class SummarizeDueStoryServiceTest {

    private val now = AiTestFixture.NOW
    private val schedule = AiTestFixture.SCHEDULE
    private val storyId = AiTestFixture.STORY_ID
    private val clock = MutableClock()
    private val store = InMemoryStoryStore()
    private val metrics = RecordingStorySummaryMetrics()
    private val llm = FakeLlmProviderPort()
    private val serializer = FakeAiOutboxEventSerializer()
    private val quarantines = FakeStoryQuarantinePersistencePort(store)
    private val service = service(AiTestFixture.WORKER_POLICY)
    private val articleFinder = StoryArticleFinder(store, store)
    private val restoreService = RestoreStoryArticleService(store, articleFinder, MergedStoryResolver(store), metrics, schedule, clock)
    private val excludeService = ExcludeStoryArticleService(
        aiStoryPersistencePort = store,
        aiStoryArticlePersistencePort = store,
        storyArticleFinder = articleFinder,
        excludedArticleNotifier = ExcludedArticleNotifier(store, serializer),
        metrics = metrics,
        schedule = schedule,
        clock = clock
    )

    private fun service(workerPolicy: SummaryWorkerPolicy): SummarizeDueStoryService {
        val roundPolicy = AiTestFixture.ROUND_POLICY
        val writer = ClaimedStoryWriter(store, store, clock)
        val quarantiner = StoryQuarantiner(quarantines, store, serializer, metrics)
        val closer = SummaryRoundCloser(
            writer = writer,
            quarantiner = quarantiner,
            excludedArticleNotifier = ExcludedArticleNotifier(store, serializer),
            aiStoryPersistencePort = store,
            aiStoryArticlePersistencePort = store,
            storySummaryPersistencePort = store,
            aiOutboxEventSerializer = serializer,
            metrics = metrics,
            roundPolicy = roundPolicy,
            workerPolicy = workerPolicy,
            schedule = schedule,
            clock = clock
        )
        val stepRunner = SummaryStepRunner(
            llmProviderPort = llm,
            writer = writer,
            roundCloser = closer,
            quarantiner = quarantiner,
            aiStoryPersistencePort = store,
            aiStoryArticlePersistencePort = store,
            storySummaryPersistencePort = store,
            aiOutboxEventSerializer = serializer,
            metrics = metrics,
            roundPolicy = roundPolicy,
            workerPolicy = workerPolicy,
            clock = clock
        )

        return SummarizeDueStoryService(store, writer, stepRunner, roundPolicy, workerPolicy, clock)
    }

    private fun newsId(index: Int): UUID = UUID.fromString("018f0000-0000-7000-8000-0000000006%02d".format(index))

    /** 제목이 `뉴스 1`부터 이어지는 미요약 기사 [count]건의 story를 저장하는 함수. */
    private fun givenStory(count: Int = 3): AiStory {
        val story = (2..count).fold(AiTestFixture.aiStory(storyId)) { story, _ -> story.accept(null, now, schedule, now) }
        store.stories[storyId] = story
        (1..count).forEach { seq ->
            put(AiTestFixture.storyArticle(newsId = newsId(seq), storyId = storyId, seq = seq.toLong(), title = "뉴스 $seq"))
        }

        return story
    }

    private fun put(article: AiStoryArticle) {
        store.articles[article.newsId] = article
    }

    private fun story(id: StoryId = storyId): AiStory = store.stories.getValue(id)

    private fun article(index: Int): AiStoryArticle = store.articles.getValue(newsId(index))

    private fun outcome(): StorySummaryOutcome? = runBlocking { service.summarizeNext()?.outcome }

    @Test
    @DisplayName("요약할 시각이 된 story가 없으면 아무것도 맡지 않는다")
    fun nothingDue() = runBlocking {
        store.stories[storyId] = AiTestFixture.aiStory()

        assertNull(service.summarizeNext())
        assertNull(story().claim)
        assertEquals(0, llm.summarizeStoryCallCount)
    }

    @Test
    @DisplayName("미요약 기사를 모두 실은 버전과 이벤트를 만들고 맡은 표시를 지운다")
    fun createVersion() = runBlocking {
        givenStory()

        val result = service.summarizeNext()

        assertEquals(StorySummaryOutcome.VERSION_CREATED, result?.outcome)
        val summary = store.summaries.single()
        assertEquals(listOf(1L, 1L, 3L), listOf(summary.version, summary.fromSeq, summary.throughSeq))
        assertEquals(3, summary.newArticleCount)
        assertEquals(StoryDevelopmentKind.DEVELOPMENT, summary.developmentKind)
        val event = serializer.serialized.single() as StorySummaryCreatedEvent
        assertEquals(now.minusSeconds(60), event.earliestCollectedAt)
        assertEquals(listOf(StoryDevelopmentKind.DEVELOPMENT to 3), metrics.steps)
        assertEquals(listOf(Triple(StoryDevelopmentKind.DEVELOPMENT, StoryDevelopmentKind.DEVELOPMENT, Duration.ZERO)), metrics.versions)
        assertEquals(1, store.outboxes.size)
        assertEquals(3, story().summarizedThroughSeq)
        assertEquals(0, story().pendingCount)
        assertNull(story().claim)
        assertNull(story().round)
    }

    @Test
    @DisplayName("한 번에 넣지 못한 기사는 앞 묶음의 초안과 함께 이어서 넣고 버전은 하나만 만든다")
    fun continueWithDraft() = runBlocking {
        givenStory(count = 5)
        llm.fittingArticles = 2

        service.summarizeNext()

        assertEquals(3, llm.summarizeStoryCallCount)
        assertEquals(llm.storyContent, llm.lastStoryPreviousSummary?.content)
        assertEquals(listOf("뉴스 5"), llm.lastStoryArticles.map { it.title })
        assertEquals(5, store.summaries.single().newArticleCount)
    }

    @Test
    @DisplayName("앞 버전이 있고 새 전개가 없으면 이벤트 없이 버전만 만든다")
    fun createVersionWithoutEvent() = runBlocking {
        val summarized = AiTestFixture.summarized(AiTestFixture.aiStory())
        clock.advance(Duration.ofHours(2))
        store.stories[storyId] = summarized.accept(null, now, schedule, now)
        store.summaries += AiTestFixture.storySummary()
        put(AiTestFixture.storyArticle(newsId = newsId(1), seq = 1))
        put(AiTestFixture.storyArticle(newsId = newsId(2), seq = 2, title = "뉴스 2"))
        llm.storyDevelopmentKind = StoryDevelopmentKind.NO_CHANGE

        assertEquals(StorySummaryOutcome.VERSION_CREATED, outcome())

        assertEquals("story 요약 본문", llm.lastStoryPreviousSummary?.content)
        assertEquals(StoryDevelopmentKind.NO_CHANGE, store.summaries.last().developmentKind)
        assertEquals(2, story().latestVersion)
        assertTrue(store.outboxes.isEmpty())
        assertEquals(listOf(Triple(StoryDevelopmentKind.NO_CHANGE, StoryDevelopmentKind.NO_CHANGE, Duration.ofHours(2))), metrics.versions)
    }

    @Test
    @DisplayName("다른 사건으로 판정된 묶음은 분리를 요청하고 응답을 기다리게 두며, 나머지 기사로 버전을 만든다")
    fun requestSplit() = runBlocking {
        givenStory()
        llm.fittingArticles = 1
        llm.beforeStoryReply = { articles ->
            llm.storyDevelopmentKind = if (articles.single().title == "뉴스 2") StoryDevelopmentKind.NEW_STORY else StoryDevelopmentKind.DEVELOPMENT
        }

        assertEquals(StorySummaryOutcome.VERSION_CREATED, outcome())

        val request = serializer.serialized.filterIsInstance<StorySplitRequestedEvent>().single()
        assertEquals(listOf(newsId(2)), request.newsIds)
        assertEquals(AiStoryArticleStatus.SPLIT_PENDING, article(2).status)
        assertEquals(request.eventKey, article(2).split.requestId)
        assertEquals(
            listOf(StoryDevelopmentKind.DEVELOPMENT to 1, StoryDevelopmentKind.NEW_STORY to 1, StoryDevelopmentKind.DEVELOPMENT to 1),
            metrics.steps
        )
        assertEquals(2, store.summaries.single().newArticleCount)
        assertEquals(2, store.outboxes.size)
    }

    @Test
    @DisplayName("분리가 거절된 기사는 다른 기사와 따로 넣고, 다시 다른 사건으로 판정돼도 이 story의 전개로 싣는다")
    fun keepSplitRejectedArticle() = runBlocking {
        givenStory()
        val rejected = article(2).awaitSplit(AiTestFixture.SPLIT_REQUEST_ID, now)
            .returnFromSplit(seq = 2, reason = SplitRejectionReason.ALL_ARTICLES)
        put(rejected)
        val batches = mutableListOf<List<String>>()
        llm.beforeStoryReply = { articles ->
            batches += articles.map { it.title }
            llm.storyDevelopmentKind = if (batches.size == 2) StoryDevelopmentKind.NEW_STORY else StoryDevelopmentKind.NO_CHANGE
        }

        assertEquals(StorySummaryOutcome.VERSION_CREATED, outcome())

        assertEquals(listOf(listOf("뉴스 1"), listOf("뉴스 2"), listOf("뉴스 3")), batches)
        assertEquals(
            listOf(StoryDevelopmentKind.DEVELOPMENT to 1, StoryDevelopmentKind.DEVELOPMENT to 1, StoryDevelopmentKind.NO_CHANGE to 1),
            metrics.steps
        )
        assertEquals(3, store.summaries.single().newArticleCount)
        assertTrue(serializer.serialized.none { it is StorySplitRequestedEvent })
    }

    @Test
    @DisplayName("입력 탓으로 실패하면 묶음을 줄여 기사 하나로 좁히고, 거듭 실패한 그 기사만 빼고 버전을 만들어 함께 알린다")
    fun excludeFailingArticle() = runBlocking {
        givenStory(count = 4)
        llm.beforeStoryReply = { articles ->
            if (articles.any { it.title == "뉴스 2" }) {
                throw AiTestFixture.llmProviderException(LlmFailureCode.LLM_INVALID_RESPONSE)
            }
        }

        assertEquals(StorySummaryOutcome.VERSION_CREATED, outcome())

        assertEquals(AiStoryArticleStatus.EXCLUDED, article(2).status)
        assertEquals(ArticleExclusionReason.INPUT_FAILURE, article(2).exclusion?.reason)
        assertEquals(listOf(ArticleExclusionReason.INPUT_FAILURE), metrics.exclusions)
        assertEquals(LlmFailureCode.LLM_INVALID_RESPONSE, article(2).exclusion?.attempts?.single()?.failureCode)
        assertEquals(3, store.summaries.single().newArticleCount)
        val excluded = serializer.serialized.filterIsInstance<StoryArticlesExcludedEvent>().single()
        assertEquals(listOf(newsId(2)), excluded.articles.map { it.newsId })
        assertEquals(4, excluded.cutSeq)
        assertTrue(story().unnotifiedExclusions.isEmpty())
        // 4건, 2건, 1건(뉴스 1), 묶음 상한을 되돌린 3건, 1건(뉴스 2) 셋, 1건(뉴스 3), 1건(뉴스 4)
        assertEquals(9, llm.summarizeStoryCallCount)
    }

    @Test
    @DisplayName("형식에 맞지 않는 초안도 입력 탓 실패로 보고 기사를 뺀다")
    fun excludeInvalidDraft() = runBlocking {
        givenStory()
        llm.beforeStoryReply = { articles -> llm.storyContent = if (articles.any { it.title == "뉴스 1" }) " " else "본문" }

        assertEquals(StorySummaryOutcome.VERSION_CREATED, outcome())

        assertEquals(ArticleExclusionReason.INVALID_DRAFT, article(1).exclusion?.reason)
        assertEquals(2, store.summaries.single().newArticleCount)
    }

    @Test
    @DisplayName("한 라운드에서 뺄 수 있는 기사 수를 넘기면 story를 격리하고 뺀 기사를 격리 알림에 싣는다")
    fun quarantineAfterExclusionLimit() = runBlocking {
        givenStory(count = 5)
        llm.storyFailure = AiTestFixture.llmProviderException(LlmFailureCode.LLM_REQUEST_REJECTED)

        assertEquals(StorySummaryOutcome.QUARANTINED, outcome())

        val quarantine = quarantines.quarantines.values.single()
        assertEquals(StoryQuarantineReason.REPEATED_INPUT_FAILURE, quarantine.reason)
        assertEquals(newsId(4), quarantine.articleNewsId)
        assertEquals(listOf(newsId(1), newsId(2), newsId(3)), quarantine.excludedNewsIds)
        val event = serializer.serialized.single() as StoryQuarantinedEvent
        assertEquals(3, event.excludedArticles.size)
        assertTrue(story().quarantined)
        assertEquals(2, story().pendingCount)
        assertNull(service.summarizeNext())
    }

    @ParameterizedTest(name = "되돌린 뒤 직접 뺌={0}")
    @ValueSource(booleans = [false, true])
    @DisplayName("격리로 이어지는 호출 사이 관리자가 제외한 기사를 되돌려도 LLM을 다시 부르지 않고 남은 제외 기사만 실어 격리한다")
    fun quarantineAfterArticleRestored(excludedAgain: Boolean) = runBlocking {
        givenStory(count = 4)
        var lastArticleCalls = 0
        llm.beforeStoryReply = { articles ->
            if (articles.map { it.title } == listOf("뉴스 4") && ++lastArticleCalls == AiTestFixture.ROUND_POLICY.singleFailureThreshold) {
                restoreService.restore(RestoreStoryArticleCommand(newsId(1)))
                if (excludedAgain) excludeService.exclude(ExcludeStoryArticleCommand(newsId(1)))
            }
            throw AiTestFixture.llmProviderException(LlmFailureCode.LLM_REQUEST_REJECTED)
        }

        assertEquals(StorySummaryOutcome.QUARANTINED, outcome())

        assertEquals(AiTestFixture.ROUND_POLICY.singleFailureThreshold, lastArticleCalls)
        assertEquals(listOf(newsId(2), newsId(3)), quarantines.quarantines.values.single().excludedNewsIds)
        val event = serializer.serialized.filterIsInstance<StoryQuarantinedEvent>().single()
        assertEquals(listOf(newsId(2), newsId(3)), event.excludedArticles.map { it.newsId })
        assertEquals(if (excludedAgain) 1 else 2, story().pendingCount)
        assertEquals(0, story().retryAttempts)
    }

    @Test
    @DisplayName("입력의 양이 한도를 넘으면 묶음만 줄이고, 기사 한 건도 넘으면 미룬다")
    fun shrinkTooLargeInput() = runBlocking {
        givenStory(count = 4)
        llm.beforeStoryReply = { articles ->
            if (articles.size > 1) throw AiTestFixture.llmProviderException(LlmFailureCode.LLM_INPUT_TOO_LARGE)
        }
        assertEquals(StorySummaryOutcome.VERSION_CREATED, outcome())
        assertTrue(store.articles.values.all { it.status == AiStoryArticleStatus.ACTIVE })

        givenStory(count = 3)
        store.summaries.clear()
        llm.storyFailure = AiTestFixture.llmProviderException(LlmFailureCode.LLM_INPUT_TOO_LARGE)

        assertEquals(StorySummaryOutcome.POSTPONED, outcome())
        assertEquals(1, story().round?.stepSize)
    }

    @Test
    @DisplayName("일시 실패하면 초안을 둔 채 미루고, 시각이 되면 이어서 같은 버전을 만든다")
    fun postponeAndResume() = runBlocking {
        givenStory(count = 4)
        llm.fittingArticles = 2
        llm.beforeStoryReply = {
            if (llm.summarizeStoryCallCount == 2) throw AiTestFixture.llmProviderException(LlmFailureCode.LLM_TIMEOUT)
        }

        assertEquals(StorySummaryOutcome.POSTPONED, outcome())
        assertEquals(now.plus(Duration.ofMinutes(1)), story().summaryDueAt)
        assertEquals(2, story().round?.cursorSeq)
        assertNull(service.summarizeNext())

        clock.advance(Duration.ofMinutes(1))
        assertEquals(StorySummaryOutcome.VERSION_CREATED, outcome())
        assertEquals(3, llm.summarizeStoryCallCount)
        assertEquals(4, store.summaries.single().newArticleCount)
    }

    @Test
    @DisplayName("저장소 오류처럼 LLM 밖의 실패도 story를 미루고, 취소는 전파한다")
    fun postponeUnexpectedFailure() = runBlocking<Unit> {
        givenStory()
        serializer.failure = IllegalStateException("serialize")
        assertEquals(StorySummaryOutcome.POSTPONED, outcome())
        assertTrue(store.summaries.isEmpty())

        clock.advance(Duration.ofMinutes(1))
        llm.beforeStoryReply = { throw CancellationException("shutdown") }
        serializer.failure = null
        store.stories[storyId] = givenStory()

        assertFailsWith<CancellationException> { service.summarizeNext() }
        assertNotNull(story().claim)
    }

    @Test
    @DisplayName("멈춘 워커의 story는 맡은 시한이 지난 뒤 저장된 초안부터 이어서 요약한다")
    fun resumeExpiredClaim() = runBlocking {
        store.stories[storyId] = givenStory(count = 3)
            .claimBy(AiTestFixture.summaryClaim(), now)
            .openRound(stepSize = AiTestFixture.STEP_SIZE, now = now)
            .applyStep(AiTestFixture.summaryStep(throughSeq = 2, articleCount = 2), now)

        assertNull(service.summarizeNext())
        clock.advance(AiTestFixture.WORKER_POLICY.claimLease)

        assertEquals(StorySummaryOutcome.VERSION_CREATED, outcome())
        assertEquals(listOf("뉴스 3"), llm.lastStoryArticles.map { it.title })
        assertEquals(1, llm.summarizeStoryCallCount)
    }

    @Test
    @DisplayName("부르는 동안 기사가 붙으면 LLM을 다시 부르지 않고 결과만 다시 저장하며, 그 기사는 다음 라운드로 남긴다")
    fun keepResultWhenArticleAttached() = runBlocking {
        givenStory()
        llm.beforeStoryReply = {
            store.stories[storyId] = story().accept(null, now, schedule, now)
            put(AiTestFixture.storyArticle(newsId = newsId(4), seq = 4, title = "뉴스 4"))
        }

        assertEquals(StorySummaryOutcome.VERSION_CREATED, outcome())

        assertEquals(1, llm.summarizeStoryCallCount)
        assertEquals(3, store.summaries.single().newArticleCount)
        assertEquals(1, story().pendingCount)
        assertEquals(now.plus(schedule.maxWait), story().summaryDueAt)
    }

    @Test
    @DisplayName("버전을 저장할 때마다 기사가 끼어들어도 LLM을 다시 부르거나 미루지 않고 저장만 되풀이한다")
    fun keepResultUnderRepeatedConflict() = runBlocking {
        givenStory()
        var attached = 0
        store.beforeWrite = { writing ->
            if (writing.latestVersion == 1L && attached < 5) {
                attached += 1
                store.stories[storyId] = story().accept(null, now, schedule, now)
                put(AiTestFixture.storyArticle(newsId = newsId(3 + attached), seq = 3L + attached, title = "뉴스 ${3 + attached}"))
            }
        }

        assertEquals(StorySummaryOutcome.VERSION_CREATED, outcome())

        assertEquals(1, llm.summarizeStoryCallCount)
        assertEquals(3, store.summaries.single().newArticleCount)
        assertEquals(5, story().pendingCount)
        assertEquals(0, story().retryAttempts)
    }

    @Test
    @DisplayName("저장을 쉬는 사이에 붙은 기사까지 읽어 첫 재시도에서 저장한다")
    fun saveWhileArticlesKeepComing() = runBlocking {
        givenStory()
        var attached = 0
        var saves = 0
        fun attach() {
            attached += 1
            store.stories[storyId] = story().accept(null, now, schedule, now)
            put(AiTestFixture.storyArticle(newsId = newsId(3 + attached), seq = 3L + attached, title = "뉴스 ${3 + attached}"))
        }
        store.beforeWrite = { writing ->
            if (writing.latestVersion == 1L) {
                saves += 1
                if (saves == 1) {
                    attach()
                    // 다음 중단 지점(다시 저장하기 전의 대기)에서 붙는 기사
                    launch { attach() }
                }
            }
        }

        assertEquals(StorySummaryOutcome.VERSION_CREATED, service.summarizeNext()?.outcome)

        assertEquals(2, attached)
        assertEquals(2, saves)
        assertEquals(1, llm.summarizeStoryCallCount)
        assertEquals(3, store.summaries.single().newArticleCount)
    }

    @Test
    @DisplayName("저장을 되풀이하다 맡은 시한이 지나면 미루지 않고 다른 워커에 남긴다")
    fun stopSavingWhenClaimExpired() = runBlocking<Unit> {
        givenStory()
        store.saveVersionResult = false
        store.beforeWrite = { writing -> if (writing.latestVersion == 1L) clock.advance(AiTestFixture.WORKER_POLICY.claimLease) }

        assertEquals(StorySummaryOutcome.CLAIM_EXPIRED, outcome())

        assertEquals(1, llm.summarizeStoryCallCount)
        assertEquals(0, story().retryAttempts)
        assertNotNull(story().round?.draft)
        assertTrue(metrics.versions.isEmpty())
    }

    @Test
    @DisplayName("라운드를 여는 사이 미요약 기사가 모두 분리로 떠나면 LLM을 부르지 않고 내려놓는다")
    fun yieldWhenEveryArticleMoved() = runBlocking {
        givenStory(count = 1)
        store.beforeWrite = { writing ->
            if (writing.round != null && story().pendingCount > 0) {
                val leaving = article(1)
                store.stories[storyId] = story().moveOut(
                    leaving = listOf(leaving),
                    remaining = PendingArticles(count = 0, oldestAttachedAt = null),
                    snapshot = null,
                    schedule = schedule,
                    now = now
                )
                put(leaving.moveBySplit(AiTestFixture.OTHER_STORY_ID, seq = 1, splitAt = now))
            }
        }
        // 기사 한 건은 첫 대기를 채워야 요약할 시각
        clock.advance(schedule.firstMaxWait)

        assertEquals(StorySummaryOutcome.YIELDED, outcome())

        assertEquals(0, llm.summarizeStoryCallCount)
        assertNull(story().claim)
        assertEquals(0, story().retryAttempts)
    }

    @Test
    @DisplayName("부르는 동안 묶음의 기사가 분리로 떠나면 그 결과를 버리고 남은 기사로 다시 부른다")
    fun discardResultWhenArticleMoved() = runBlocking {
        givenStory()
        llm.beforeStoryReply = {
            if (llm.summarizeStoryCallCount == 1) {
                val leaving = article(2)
                store.stories[storyId] = story().moveOut(
                    leaving = listOf(leaving),
                    remaining = PendingArticles(count = 2, oldestAttachedAt = now),
                    snapshot = null,
                    schedule = schedule,
                    now = now
                )
                put(leaving.moveBySplit(AiTestFixture.OTHER_STORY_ID, seq = 1, splitAt = now))
            }
        }

        assertEquals(StorySummaryOutcome.VERSION_CREATED, outcome())

        assertEquals(2, llm.summarizeStoryCallCount)
        assertEquals(listOf("뉴스 1", "뉴스 3"), llm.lastStoryArticles.map { it.title })
        assertEquals(2, store.summaries.single().newArticleCount)
    }

    @Test
    @DisplayName("부르는 동안 관리자가 묶음의 기사를 빼면 그 결과를 버리고 남은 기사로 다시 부른다")
    fun discardResultWhenArticleExcluded() = runBlocking {
        givenStory()
        llm.beforeStoryReply = {
            if (llm.summarizeStoryCallCount == 1) excludeService.exclude(ExcludeStoryArticleCommand(newsId(2)))
        }

        assertEquals(StorySummaryOutcome.VERSION_CREATED, outcome())

        assertEquals(2, llm.summarizeStoryCallCount)
        assertEquals(listOf("뉴스 1", "뉴스 3"), llm.lastStoryArticles.map { it.title })
        assertEquals(2, store.summaries.single().newArticleCount)
    }

    @Test
    @DisplayName("부르는 동안 다른 워커가 이어 맡았거나 story가 흡수되면 결과를 버리고 끝낸다")
    fun stopWhenClaimLost() = runBlocking {
        givenStory()
        llm.beforeStoryReply = { store.stories[storyId] = story().mergeInto(AiTestFixture.OTHER_STORY_ID, now) }
        assertEquals(StorySummaryOutcome.CLAIM_LOST, outcome())

        givenStory()
        val taken = AiTestFixture.summaryClaim(expiresAt = now.plus(Duration.ofHours(1)))
        llm.beforeStoryReply = {
            clock.advance(AiTestFixture.WORKER_POLICY.claimLease)
            store.stories[storyId] = story().claimBy(taken, clock.instant())
        }
        assertEquals(StorySummaryOutcome.CLAIM_LOST, outcome())

        assertEquals(taken, story().claim)
        assertTrue(store.summaries.isEmpty())
    }

    @Test
    @DisplayName("한 번에 진행할 묶음 수나 시간을 채우면 남은 요약을 두고 다음 차례로 넘긴다")
    fun yieldWhenExhausted() = runBlocking {
        val policy = AiTestFixture.WORKER_POLICY
        val bySteps = service(policy.copy(maxStepsPerClaim = 2))
        givenStory(count = 3)
        llm.fittingArticles = 1

        // 라운드를 여는 것도 한 걸음
        assertEquals(StorySummaryOutcome.YIELDED, bySteps.summarizeNext()?.outcome)
        assertEquals(1, story().round?.cursorSeq)
        assertNull(story().claim)
        assertEquals(now, story().summaryDueAt)

        llm.beforeStoryReply = { clock.advance(policy.maxClaimDuration) }
        assertEquals(StorySummaryOutcome.YIELDED, outcome())
        assertEquals(2, story().round?.cursorSeq)
    }

    @Test
    @DisplayName("초안에 실은 기사 수가 저장된 수와 다르면 라운드를 다시 열고, 거듭 다르면 격리한다")
    fun restartInconsistentRound() = runBlocking {
        givenStory()
        llm.beforeStoryReply = { articles -> if (articles.size == 3) put(article(1).exclude(AiTestFixture.articleExclusion())) }
        store.stories[storyId] = story().claimBy(AiTestFixture.summaryClaim(expiresAt = now), now)
            .openRound(stepSize = AiTestFixture.STEP_SIZE, now = now)
            .applyStep(AiTestFixture.summaryStep(throughSeq = 3, articleCount = 3), now)
        put(article(1).exclude(AiTestFixture.articleExclusion()))

        assertEquals(StorySummaryOutcome.VERSION_CREATED, outcome())
        assertEquals(2, store.summaries.single().newArticleCount)
        assertEquals(listOf(DraftDiscardReason.ARTICLE_COUNT_MISMATCH), metrics.discardedDrafts)

        givenStory()
        var stale = story().openRound(stepSize = AiTestFixture.STEP_SIZE, now = now)
        val pending = PendingArticles(count = 3, oldestAttachedAt = now)
        repeat(AiTestFixture.ROUND_POLICY.maxConsecutiveRestarts - 1) { stale = stale.restartRound(pending, now) }
        store.stories[storyId] = stale.applyStep(AiTestFixture.summaryStep(throughSeq = 3, articleCount = 2, afterSeq = 0), now)

        assertEquals(StorySummaryOutcome.QUARANTINED, outcome())
        assertEquals(StoryQuarantineReason.ROUND_INCONSISTENT, quarantines.quarantines.values.single().reason)
        assertEquals(DraftDiscardReason.STORY_QUARANTINED, metrics.discardedDrafts.last())
    }

    @Test
    @DisplayName("실은 기사가 없으면 버전 없이 라운드를 닫고, 뺀 기사가 있으면 알린다")
    fun closeWithoutVersion() = runBlocking {
        givenStory()
        llm.storyFailure = AiTestFixture.llmProviderException(LlmFailureCode.LLM_REQUEST_REJECTED)

        assertEquals(StorySummaryOutcome.CLOSED_WITHOUT_VERSION, outcome())

        assertTrue(store.summaries.isEmpty())
        assertEquals(0, story().latestVersion)
        assertEquals(3, story().summarizedThroughSeq)
        assertNull(story().summaryDueAt)
        val excluded = serializer.serialized.single() as StoryArticlesExcludedEvent
        assertEquals(3, excluded.articles.size)
        assertEquals(1, store.outboxes.size)
    }
}
