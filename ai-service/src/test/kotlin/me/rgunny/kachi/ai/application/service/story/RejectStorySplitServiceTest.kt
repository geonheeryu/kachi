package me.rgunny.kachi.ai.application.service.story

import java.util.UUID
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlinx.coroutines.runBlocking
import me.rgunny.kachi.ai.application.exception.StoryRecordConflictException
import me.rgunny.kachi.ai.application.port.inbound.story.model.RejectStorySplitCommand
import me.rgunny.kachi.ai.domain.story.AiStoryArticle
import me.rgunny.kachi.ai.domain.story.AiStoryArticleStatus
import me.rgunny.kachi.ai.domain.story.SplitRejectionReason
import me.rgunny.kachi.ai.fake.InMemoryStoryStore
import me.rgunny.kachi.ai.fixture.AiTestFixture
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test

@DisplayName("RejectStorySplitService")
class RejectStorySplitServiceTest {

    private val now = AiTestFixture.NOW
    private val store = InMemoryStoryStore()
    private val service = RejectStorySplitService(
        aiStoryPersistencePort = store,
        aiStoryArticlePersistencePort = store,
        schedule = AiTestFixture.SCHEDULE,
        clock = AiTestFixture.CLOCK
    )

    private fun newsId(index: Int): UUID = UUID.fromString("018f0000-0000-7000-8000-00000000050$index")

    private fun article(index: Int): AiStoryArticle = store.articles.getValue(newsId(index))

    private fun command(
        requestId: String = AiTestFixture.SPLIT_REQUEST_ID,
        reason: SplitRejectionReason = SplitRejectionReason.TOO_SIMILAR
    ): RejectStorySplitCommand {
        return RejectStorySplitCommand(
            storyId = AiTestFixture.STORY_ID,
            requestId = requestId,
            newsIds = listOf(newsId(1), newsId(2), newsId(3)),
            reason = reason
        )
    }

    /** 요약이 지나간 story에서 앞의 두 기사가 분리 응답을 기다리는 상태를 저장하는 함수. */
    @BeforeEach
    fun saveWaitingArticles() {
        val story = (2..3).fold(AiTestFixture.aiStory()) { story, _ -> story.accept(null, now, AiTestFixture.SCHEDULE, now) }
        store.stories[AiTestFixture.STORY_ID] = AiTestFixture.summarized(story)
        (1..3).forEach { seq ->
            val article = AiTestFixture.storyArticle(newsId = newsId(seq), seq = seq.toLong())
            store.articles[newsId(seq)] = if (seq < 3) article.awaitSplit(AiTestFixture.SPLIT_REQUEST_ID, now) else article
        }
    }

    @Test
    @DisplayName("기다리던 기사만 새 번호의 미요약 기사로 되돌리고 다시 요청하지 않을 기사로 표시한다")
    fun returnWaitingArticles() = runBlocking {
        val result = service.reject(command())

        assertEquals(2, result.returnedCount)
        assertEquals(listOf(4L, 5L, 3L), (1..3).map { article(it).seq })
        assertEquals(AiStoryArticleStatus.ACTIVE, article(1).status)
        assertTrue(article(1).split.rejected)
        val story = store.stories.getValue(AiTestFixture.STORY_ID)
        assertEquals(2, story.pendingCount)
        assertEquals(5, story.lastSeq)
        assertEquals(now.plus(AiTestFixture.SCHEDULE.maxWait), story.summaryDueAt)
    }

    @Test
    @DisplayName("병합으로 다른 story에 놓인 기사는 그 story에서 되돌린다")
    fun returnInStoryAfterMerge() = runBlocking {
        store.stories[AiTestFixture.OTHER_STORY_ID] = AiTestFixture.aiStory(storyId = AiTestFixture.OTHER_STORY_ID)
        (1..2).forEach { store.articles[newsId(it)] = article(it).moveByMerge(AiTestFixture.OTHER_STORY_ID, it + 10L) }

        service.reject(command(reason = SplitRejectionReason.STORY_MERGED))

        assertEquals(AiTestFixture.OTHER_STORY_ID, article(1).storyId)
        assertEquals(listOf(2L, 3L), listOf(article(1).seq, article(2).seq))
        assertFalse(article(1).split.rejected)
        assertEquals(3, store.stories.getValue(AiTestFixture.OTHER_STORY_ID).pendingCount)
    }

    @Test
    @DisplayName("다른 요청의 거절과 다시 전달된 거절은 아무것도 바꾸지 않는다")
    fun ignoreOtherRequest() = runBlocking {
        assertEquals(0, service.reject(command(requestId = "split:other")).returnedCount)
        service.reject(command())

        assertEquals(0, service.reject(command()).returnedCount)

        assertEquals(5, store.stories.getValue(AiTestFixture.STORY_ID).lastSeq)
    }

    @Test
    @DisplayName("CAS 경합이 상한을 넘으면 예외로 올려 재전달에 맡긴다")
    fun conflictExhaustsRetries() = runBlocking<Unit> {
        store.mergeResult = false

        assertFailsWith<StoryRecordConflictException> { service.reject(command()) }
    }
}
