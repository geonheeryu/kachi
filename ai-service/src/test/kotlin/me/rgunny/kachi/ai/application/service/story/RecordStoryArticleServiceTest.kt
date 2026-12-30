package me.rgunny.kachi.ai.application.service.story

import java.time.Instant
import java.util.UUID
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlinx.coroutines.runBlocking
import me.rgunny.kachi.ai.application.exception.StoryRecordConflictException
import me.rgunny.kachi.ai.application.port.inbound.story.model.RecordStoryArticleCommand
import me.rgunny.kachi.ai.application.port.outbound.story.AiStoryArticlePersistencePort
import me.rgunny.kachi.ai.application.port.outbound.story.model.RecordStoryArticleOutcome
import me.rgunny.kachi.ai.domain.keyword.AiKeyword
import me.rgunny.kachi.ai.domain.story.AiStory
import me.rgunny.kachi.ai.domain.story.AiStoryArticle
import me.rgunny.kachi.ai.domain.story.AiStoryArticleStatus
import me.rgunny.kachi.ai.domain.story.StoryId
import me.rgunny.kachi.ai.fake.InMemoryStoryStore
import me.rgunny.kachi.ai.fixture.AiTestFixture
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test

@DisplayName("RecordStoryArticleService")
class RecordStoryArticleServiceTest {

    private val store = InMemoryStoryStore()
    private val service = service(store)

    private fun service(articlePort: AiStoryArticlePersistencePort): RecordStoryArticleService {
        return RecordStoryArticleService(
            aiStoryPersistencePort = store,
            aiStoryArticlePersistencePort = articlePort,
            mergedStoryResolver = MergedStoryResolver(store),
            schedule = AiTestFixture.SCHEDULE,
            clock = AiTestFixture.CLOCK
        )
    }

    private fun command(
        storyId: StoryId = AiTestFixture.STORY_ID,
        newsId: UUID = AiTestFixture.NEWS_ID,
        keywords: List<String> = listOf("NVIDIA"),
        articleCount: Int = 1,
        storyVersion: Long = articleCount - 1L,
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
            snapshot = AiTestFixture.storySnapshot(storyVersion, keywords, articleCount),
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
        assertEquals(1, store.articles.values.single().seq)
        assertEquals(COLLECTED_AT, store.articles.values.single().collectedAt)
    }

    @Test
    @DisplayName("이후 기사는 이어지는 일련번호를 받고 story는 마지막 스냅샷을 갖는다")
    fun accumulateArticles() = runBlocking {
        service.record(command(newsId = newsId(1)))
        service.record(command(newsId = newsId(2), articleCount = 2))
        service.record(command(newsId = newsId(3), articleCount = 3, keywords = listOf("NVIDIA", "GPU")))

        val story = store.stories.getValue(AiTestFixture.STORY_ID)
        assertEquals(3, story.pendingCount)
        assertEquals(listOf(AiKeyword.of("NVIDIA"), AiKeyword.of("GPU")), story.keywords)
        assertEquals(3, story.articleCount)
        assertEquals(listOf(1L, 2L, 3L), (1..3).map { store.articles.getValue(newsId(it)).seq })
    }

    @Test
    @DisplayName("순서가 뒤바뀌어 온 옛 스냅샷은 story의 키워드와 기사 수를 되돌리지 않는다")
    fun ignoreStaleSnapshot() = runBlocking {
        service.record(command(newsId = newsId(2), articleCount = 2, keywords = listOf("NVIDIA", "GPU")))

        service.record(command(newsId = newsId(1), articleCount = 1))

        val story = store.stories.getValue(AiTestFixture.STORY_ID)
        assertEquals(2, story.pendingCount)
        assertEquals(2, story.articleCount)
        assertEquals(listOf(AiKeyword.of("NVIDIA"), AiKeyword.of("GPU")), story.keywords)
    }

    @Test
    @DisplayName("같은 기사의 재전달은 replayed로 끝낸다")
    fun replayRecordedArticle() = runBlocking {
        (1..3).forEach { service.record(command(newsId = newsId(it), articleCount = it)) }

        val result = service.record(command(newsId = newsId(3), articleCount = 3))

        assertTrue(result.replayed)
        assertEquals(3, store.articles.size)
        assertEquals(3, store.stories.getValue(AiTestFixture.STORY_ID).pendingCount)
    }

    @Test
    @DisplayName("같은 제목의 기사는 기록만 하고 미요약에 세지 않는다")
    fun recordRepeatedTitleOnly() = runBlocking {
        service.record(command(newsId = newsId(1), title = "\"실적\" 발표"))

        val result = service.record(command(newsId = newsId(2), title = "실적 발표", articleCount = 2))

        assertFalse(result.replayed)
        assertEquals(AiStoryArticleStatus.REPEATED, store.articles.getValue(newsId(2)).status)
        val story = store.stories.getValue(AiTestFixture.STORY_ID)
        assertEquals(1, story.pendingCount)
        assertEquals(2, story.articleCount)
    }

    @Test
    @DisplayName("새 키워드가 붙은 기사는 제목이 같아도 미요약으로 센다")
    fun acceptRepeatedTitleWithNewKeyword() = runBlocking {
        service.record(command(newsId = newsId(1), title = "실적 발표"))

        service.record(
            command(newsId = newsId(2), title = "실적 발표", articleCount = 2, keywords = listOf("NVIDIA", "GPU"))
        )

        assertEquals(AiStoryArticleStatus.ACTIVE, store.articles.getValue(newsId(2)).status)
        val story = store.stories.getValue(AiTestFixture.STORY_ID)
        assertEquals(2, story.pendingCount)
        assertEquals(listOf(AiKeyword.of("NVIDIA"), AiKeyword.of("GPU")), story.keywords)
    }

    @Test
    @DisplayName("병합으로 들어온 키워드가 아직 버전에 없으면 제목이 같아도 미요약으로 센다")
    fun acceptRepeatedTitleWithMergedKeyword() = runBlocking {
        service.record(command(newsId = newsId(1), title = "실적 발표"))
        store.stories[AiTestFixture.STORY_ID] = AiTestFixture.summarized(store.stories.getValue(AiTestFixture.STORY_ID))
            .absorb(
                absorbed = AiStory.trackMerged(AiTestFixture.OTHER_STORY_ID, AiTestFixture.STORY_ID, AiTestFixture.NOW),
                splitPendingCount = 0,
                snapshot = AiTestFixture.storySnapshot(2, listOf("NVIDIA", "GPU"), 2),
                schedule = AiTestFixture.SCHEDULE,
                now = AiTestFixture.NOW
            )

        service.record(
            command(newsId = newsId(2), title = "실적 발표", articleCount = 2, keywords = listOf("NVIDIA", "GPU"))
        )

        assertEquals(AiStoryArticleStatus.ACTIVE, store.articles.getValue(newsId(2)).status)
        assertEquals(1, store.stories.getValue(AiTestFixture.STORY_ID).pendingCount)
    }

    @Test
    @DisplayName("분리로 떠난 키워드를 실은 늦은 이벤트는 새 키워드로 보지 않는다")
    fun ignoreDepartedKeywordOfLateEvent() = runBlocking {
        service.record(command(newsId = newsId(1), title = "실적 발표", articleCount = 5))

        service.record(
            command(newsId = newsId(2), title = "실적 발표", articleCount = 2, keywords = listOf("NVIDIA", "GPU"))
        )

        assertEquals(AiStoryArticleStatus.REPEATED, store.articles.getValue(newsId(2)).status)
        assertEquals(listOf(AiKeyword.of("NVIDIA")), store.stories.getValue(AiTestFixture.STORY_ID).keywords)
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

        assertEquals(AiStoryArticleStatus.ACTIVE, store.articles.getValue(newsId(2)).status)
        assertEquals(AiStoryArticleStatus.REPEATED, store.articles.getValue(newsId(3)).status)
        assertEquals(2, store.stories.getValue(AiTestFixture.STORY_ID).pendingCount)
    }

    @Test
    @DisplayName("다른 story에 있는 제목은 같은 제목으로 보지 않는다")
    fun compareTitleWithinStory() = runBlocking {
        service.record(command(newsId = newsId(1), title = "실적 발표"))
        service.record(command(storyId = AiTestFixture.OTHER_STORY_ID, newsId = newsId(2), title = "다른 기사"))

        service.record(command(storyId = AiTestFixture.OTHER_STORY_ID, newsId = newsId(3), title = "실적 발표"))

        assertEquals(AiStoryArticleStatus.ACTIVE, store.articles.getValue(newsId(3)).status)
        assertEquals(2, store.stories.getValue(AiTestFixture.OTHER_STORY_ID).pendingCount)
    }

    @Test
    @DisplayName("버전 0으로 온 첫 기사를 기록하고 이어 온 버전 1의 스냅샷을 반영한다")
    fun recordFromFirstSourceVersion() = runBlocking {
        service.record(command(storyVersion = 0))
        service.record(
            command(newsId = newsId(1), keywords = listOf("NVIDIA", "GPU"), articleCount = 2, storyVersion = 1)
        )

        val story = store.stories.getValue(AiTestFixture.STORY_ID)
        assertEquals(1, store.articles.getValue(AiTestFixture.NEWS_ID).seq)
        assertEquals(2, store.articles.getValue(newsId(1)).seq)
        assertEquals(1, story.sourceVersion)
        assertEquals(2, story.articleCount)
        assertEquals(listOf("NVIDIA", "GPU"), story.keywords.map { it.value })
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

        val result = service.record(command(storyId = AiTestFixture.OTHER_STORY_ID, newsId = newsId(1), storyVersion = 9))

        assertEquals(AiTestFixture.STORY_ID, result.storyId)
        assertEquals(AiTestFixture.STORY_ID, store.articles.getValue(newsId(1)).storyId)
        val story = store.stories.getValue(AiTestFixture.STORY_ID)
        assertEquals(2, story.pendingCount)
        assertEquals(2, store.articles.getValue(newsId(1)).seq)
        assertEquals(1, story.sourceVersion)
    }

    @Test
    @DisplayName("흡수 체인의 story 상태가 없으면 예외로 올린다")
    fun failOnBrokenChain() = runBlocking<Unit> {
        store.stories[AiTestFixture.OTHER_STORY_ID] = AiStory.trackMerged(
            storyId = AiTestFixture.OTHER_STORY_ID,
            mergedInto = AiTestFixture.STORY_ID,
            now = AiTestFixture.NOW
        )

        assertFailsWith<IllegalStateException> { service.record(command(storyId = AiTestFixture.OTHER_STORY_ID)) }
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
