package me.rgunny.kachi.ai.application.service.story

import java.time.Duration
import java.time.Instant
import java.util.UUID
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.runBlocking
import me.rgunny.kachi.ai.application.exception.StoryRecordConflictException
import me.rgunny.kachi.ai.application.port.inbound.story.model.RecordStoryArticleCommand
import me.rgunny.kachi.ai.application.port.outbound.story.AiStoryArticlePersistencePort
import me.rgunny.kachi.ai.application.port.outbound.story.model.RecordStoryArticleOutcome
import me.rgunny.kachi.ai.domain.keyword.AiKeyword
import me.rgunny.kachi.ai.domain.story.AiStory
import me.rgunny.kachi.ai.domain.story.AiStoryArticle
import me.rgunny.kachi.ai.domain.story.StoryId
import me.rgunny.kachi.ai.fake.InMemoryStoryStore
import me.rgunny.kachi.ai.fake.RecordingSummarizeStoryUseCase
import me.rgunny.kachi.ai.fixture.AiTestFixture
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test

@DisplayName("RecordStoryArticleService")
class RecordStoryArticleServiceTest {

    private val store = InMemoryStoryStore()
    private val summarizer = RecordingSummarizeStoryUseCase()
    private val service = service(store)

    private fun service(articlePort: AiStoryArticlePersistencePort): RecordStoryArticleService {
        return RecordStoryArticleService(
            aiStoryPersistencePort = store,
            aiStoryArticlePersistencePort = articlePort,
            summarizeStoryUseCase = summarizer,
            policy = AiTestFixture.storySummaryPolicy(minNewArticles = 3),
            clock = AiTestFixture.CLOCK
        )
    }

    private fun command(
        storyId: StoryId = AiTestFixture.STORY_ID,
        newsId: UUID = AiTestFixture.NEWS_ID,
        keywords: List<String> = listOf("NVIDIA"),
        articleCount: Int = 1,
        title: String = "기사 $newsId"
    ): RecordStoryArticleCommand {
        return RecordStoryArticleCommand(
            storyId = storyId,
            newsId = newsId,
            source = "GOOGLE",
            title = title,
            excerpt = "발췌문",
            url = "https://news.example.com/1",
            publishedAt = AiTestFixture.NOW,
            collectedAt = COLLECTED_AT,
            storyKeywords = keywords.map(AiKeyword::of),
            storyArticleCount = articleCount,
            attachedAt = AiTestFixture.NOW
        )
    }

    private fun newsId(index: Int): UUID = UUID.fromString("018f0000-0000-7000-8000-00000000020$index")

    @Test
    @DisplayName("모르는 story의 첫 기사는 상태를 열며 기록한다")
    fun openStoryOnFirstArticle() = runBlocking {
        val result = service.record(command())

        assertFalse(result.replayed)
        assertEquals(AiTestFixture.STORY_ID, result.storyId)
        assertEquals(1, store.stories.getValue(AiTestFixture.STORY_ID).pendingCount)
        assertEquals(COLLECTED_AT, store.articles.values.single().collectedAt)
        assertNull(result.summary)
        assertTrue(summarizer.commands.isEmpty())
    }

    @Test
    @DisplayName("이후 기사는 상태를 누적하고 미요약이 임계에 닿으면 그 자리에서 요약한다")
    fun triggerSummaryAtThreshold() = runBlocking {
        service.record(command(newsId = newsId(1)))
        service.record(command(newsId = newsId(2), articleCount = 2))
        assertTrue(summarizer.commands.isEmpty())

        service.record(command(newsId = newsId(3), articleCount = 3, keywords = listOf("NVIDIA", "GPU")))

        assertEquals(listOf(AiTestFixture.STORY_ID), summarizer.commands.map { it.storyId })
        val story = store.stories.getValue(AiTestFixture.STORY_ID)
        assertEquals(3, story.pendingCount)
        assertEquals(listOf(AiKeyword.of("NVIDIA"), AiKeyword.of("GPU")), story.keywords)
        assertEquals(3, story.articleCount)
    }

    @Test
    @DisplayName("마지막 버전에서 최소 간격이 지나지 않으면 미요약이 임계에 닿아도 요약하지 않는다")
    fun waitForIntervalAfterLatestVersion() = runBlocking {
        store.stories[AiTestFixture.STORY_ID] = AiTestFixture.aiStory()
            .summarized(1, null, AiTestFixture.NOW.minus(Duration.ofMinutes(29)))

        (1..3).forEach { service.record(command(newsId = newsId(it), articleCount = it + 1)) }

        assertEquals(3, store.stories.getValue(AiTestFixture.STORY_ID).pendingCount)
        assertTrue(summarizer.commands.isEmpty())
    }

    @Test
    @DisplayName("같은 기사의 재전달은 replayed로 끝내되 트리거는 다시 평가한다")
    fun replayEvaluatesTriggerAgain() = runBlocking {
        (1..3).forEach { service.record(command(newsId = newsId(it), articleCount = it)) }
        summarizer.commands.clear()

        val result = service.record(command(newsId = newsId(3), articleCount = 3))

        assertTrue(result.replayed)
        assertEquals(1, summarizer.commands.size)
        assertEquals(3, store.articles.size)
    }

    @Test
    @DisplayName("같은 제목의 기사는 기록만 하고 미요약에 세지 않는다")
    fun recordRepeatedTitleOnly() = runBlocking {
        service.record(command(newsId = newsId(1), title = "실적 발표 - A일보"))

        val result = service.record(command(newsId = newsId(2), title = "실적 발표 - B일보", articleCount = 2))

        assertFalse(result.replayed)
        assertTrue(store.articles.getValue(newsId(2)).repeated)
        val story = store.stories.getValue(AiTestFixture.STORY_ID)
        assertEquals(1, story.pendingCount)
        assertEquals(2, story.articleCount)
    }

    @Test
    @DisplayName("같은 제목의 기사는 미요약이 임계를 넘은 story에 붙어도 요약을 시작하지 않는다")
    fun repeatedTitleDoesNotTrigger() = runBlocking {
        (1..3).forEach { service.record(command(newsId = newsId(it), title = "기사 $it", articleCount = it)) }
        summarizer.commands.clear()

        val result = service.record(command(newsId = newsId(4), title = "기사 1", articleCount = 4))

        assertNull(result.summary)
        assertTrue(summarizer.commands.isEmpty())
    }

    @Test
    @DisplayName("새 키워드가 붙은 기사는 제목이 같아도 미요약으로 센다")
    fun acceptRepeatedTitleWithNewKeyword() = runBlocking {
        service.record(command(newsId = newsId(1), title = "실적 발표"))

        service.record(
            command(newsId = newsId(2), title = "실적 발표", articleCount = 2, keywords = listOf("NVIDIA", "GPU"))
        )

        assertFalse(store.articles.getValue(newsId(2)).repeated)
        val story = store.stories.getValue(AiTestFixture.STORY_ID)
        assertEquals(2, story.pendingCount)
        assertEquals(listOf(AiKeyword.of("NVIDIA"), AiKeyword.of("GPU")), story.keywords)
    }

    @Test
    @DisplayName("병합으로 들어온 키워드가 아직 버전에 없으면 제목이 같아도 미요약으로 센다")
    fun acceptRepeatedTitleWithMergedKeyword() = runBlocking {
        service.record(command(newsId = newsId(1), title = "실적 발표"))
        store.stories[AiTestFixture.STORY_ID] = store.stories.getValue(AiTestFixture.STORY_ID)
            .summarized(1, null, AiTestFixture.NOW)
            .absorb(0, null, listOf(AiKeyword.of("GPU")), AiTestFixture.NOW)

        service.record(
            command(newsId = newsId(2), title = "실적 발표", articleCount = 2, keywords = listOf("NVIDIA", "GPU"))
        )

        assertFalse(store.articles.getValue(newsId(2)).repeated)
        assertEquals(1, store.stories.getValue(AiTestFixture.STORY_ID).pendingCount)
    }

    @Test
    @DisplayName("기록이 경합으로 밀리면 그사이 붙은 기사와 제목을 다시 비교한다")
    fun compareTitleAgainAfterConflict() = runBlocking {
        service.record(command(newsId = newsId(1)))
        val racingPort = object : AiStoryArticlePersistencePort by store {
            private var raced = false

            override suspend fun attach(
                article: AiStoryArticle,
                story: AiStory,
                expectedVersion: Long
            ): RecordStoryArticleOutcome {
                if (!raced) {
                    raced = true
                    service.record(command(newsId = newsId(2), title = "실적 발표", articleCount = 2))
                }

                return store.attach(article, story, expectedVersion)
            }
        }

        service(racingPort).record(command(newsId = newsId(3), title = "실적 발표", articleCount = 3))

        assertFalse(store.articles.getValue(newsId(2)).repeated)
        assertTrue(store.articles.getValue(newsId(3)).repeated)
        assertEquals(2, store.stories.getValue(AiTestFixture.STORY_ID).pendingCount)
    }

    @Test
    @DisplayName("다른 story에 있는 제목은 같은 제목으로 보지 않는다")
    fun compareTitleWithinStory() = runBlocking {
        service.record(command(newsId = newsId(1), title = "실적 발표"))
        service.record(command(storyId = AiTestFixture.OTHER_STORY_ID, newsId = newsId(2), title = "다른 기사"))

        service.record(command(storyId = AiTestFixture.OTHER_STORY_ID, newsId = newsId(3), title = "실적 발표"))

        assertFalse(store.articles.getValue(newsId(3)).repeated)
        assertEquals(2, store.stories.getValue(AiTestFixture.OTHER_STORY_ID).pendingCount)
    }

    @Test
    @DisplayName("흡수된 story로 온 늦은 기사는 흡수한 story로 귀속한다")
    fun redirectToAbsorbingStory() = runBlocking {
        store.stories[AiTestFixture.STORY_ID] = AiTestFixture.aiStory()
        store.stories[AiTestFixture.OTHER_STORY_ID] = AiStory.trackMerged(
            storyId = AiTestFixture.OTHER_STORY_ID,
            mergedInto = AiTestFixture.STORY_ID,
            now = AiTestFixture.NOW
        )

        val result = service.record(command(storyId = AiTestFixture.OTHER_STORY_ID, newsId = newsId(1)))

        assertEquals(AiTestFixture.STORY_ID, result.storyId)
        assertEquals(AiTestFixture.STORY_ID, store.articles.getValue(newsId(1)).storyId)
        assertEquals(2, store.stories.getValue(AiTestFixture.STORY_ID).pendingCount)
    }

    @Test
    @DisplayName("CAS 경합이 상한을 넘으면 예외로 올려 재전달에 맡긴다")
    fun conflictExhaustsRetries() = runBlocking<Unit> {
        store.stories[AiTestFixture.STORY_ID] = AiTestFixture.aiStory()
        store.attachOutcomeOverride = RecordStoryArticleOutcome.STORY_CHANGED

        assertFailsWith<StoryRecordConflictException> {
            service.record(command(newsId = newsId(1)))
        }
    }

    private companion object {
        val COLLECTED_AT: Instant = AiTestFixture.NOW.minusSeconds(60)
    }
}
