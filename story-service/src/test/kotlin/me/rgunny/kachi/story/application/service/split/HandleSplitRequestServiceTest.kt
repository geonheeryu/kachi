package me.rgunny.kachi.story.application.service.split

import java.time.Duration
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.runBlocking
import me.rgunny.kachi.story.application.exception.StoryOperationErrorCode
import me.rgunny.kachi.story.application.exception.StoryOperationException
import me.rgunny.kachi.story.application.port.inbound.split.model.HandleSplitRequestCommand
import me.rgunny.kachi.story.application.port.outbound.candidateindex.model.IndexedArticle
import me.rgunny.kachi.story.application.port.outbound.outbox.model.StorySplitEvent
import me.rgunny.kachi.story.application.port.outbound.outbox.model.StorySplitRejectedEvent
import me.rgunny.kachi.story.application.port.outbound.story.model.ReorganizeOutcome
import me.rgunny.kachi.story.domain.NewsId
import me.rgunny.kachi.story.domain.SplitRejectionReason
import me.rgunny.kachi.story.domain.Story
import me.rgunny.kachi.story.domain.StoryArticle
import me.rgunny.kachi.story.domain.StoryId
import me.rgunny.kachi.story.domain.outbox.StoryOutboxEventType
import me.rgunny.kachi.story.fake.FakeStoryOutboxEventSerializer
import me.rgunny.kachi.story.fake.InMemoryCandidateIndexPort
import me.rgunny.kachi.story.fake.InMemoryStoryStore
import me.rgunny.kachi.story.fixture.StoryTestFixture
import me.rgunny.kachi.story.fixture.StoryTestFixture.NOW
import me.rgunny.kachi.story.fixture.StoryTestFixture.article
import me.rgunny.kachi.story.fixture.StoryTestFixture.assemblyPolicy
import me.rgunny.kachi.story.fixture.StoryTestFixture.embedding
import me.rgunny.kachi.story.fixture.StoryTestFixture.newsId
import me.rgunny.kachi.story.fixture.StoryTestFixture.unitEmbedding
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test

/**
 * 분리 요청 처리 규칙을 fake 포트로 검증한다.
 *
 * (1, 0)과 (0, 1)의 코사인은 0이고 (1, 0)과 (0.75, 0.25)의 코사인은 약 0.949다. θ_high는 0.70이다.
 */
@DisplayName("HandleSplitRequestService")
class HandleSplitRequestServiceTest {
    private val store = InMemoryStoryStore()
    private val index = InMemoryCandidateIndexPort()
    private val serializer = FakeStoryOutboxEventSerializer()

    @Test
    @DisplayName("서로 먼 기사 묶음은 나뉘고 두 story가 서로를 noMergeWith에 갖는다")
    fun splitDistantArticles() = runBlocking {
        val story = seedStory(
            article(newsId = newsId(1), embedding = embedding(1f, 0f)),
            article(newsId = newsId(2), embedding = embedding(0f, 1f)),
            article(newsId = newsId(3), embedding = embedding(0f, 1f))
        )

        val result = service().handle(command(story.id, listOf(newsId(2), newsId(3))))

        val newStoryId = result.newStoryId!!
        assertEquals(2, result.movedArticleCount)
        assertTrue(result.rejectedArticleCounts.isEmpty())
        assertFalse(result.replayed)

        val original = store.stories.getValue(story.id)
        assertEquals(1, original.articleCount)
        assertEquals(setOf(newStoryId), original.noMergeWith)
        assertEquals(story.version + 1, original.version)
        val newStory = store.stories.getValue(newStoryId)
        assertEquals(2, newStory.articleCount)
        assertEquals(setOf(story.id), newStory.noMergeWith)
        assertEquals(story.id, newStory.parentStoryId)
        assertEquals(newStoryId, store.articles.getValue(newsId(2)).storyId)
        assertEquals(newStoryId, store.articles.getValue(newsId(3)).storyId)
        assertEquals(story.id, store.articles.getValue(newsId(1)).storyId)
        assertEquals(newStoryId, index.points.getValue(newsId(2)).storyId)
        assertEquals(story.id, index.points.getValue(newsId(1)).storyId)
        assertEquals(setOf(REQUEST_ID), store.processedRequestIds)

        val outbox = store.outboxes.single()
        assertEquals(StoryOutboxEventType.SPLIT, outbox.eventType)
        val event = serializer.serialized.single() as StorySplitEvent
        assertEquals(story.id.value, event.storyId)
        assertEquals(newStoryId.value, event.newStoryId)
        assertEquals(listOf(newsId(2).value, newsId(3).value), event.newsIds)
        assertEquals(original.version, event.storyVersion)
        assertEquals(newStory.version, event.newStoryVersion)
        assertEquals(FakeStoryOutboxEventSerializer.payloadOf(event), outbox.payload)
    }

    @Test
    @DisplayName("가까운 묶음은 TOO_SIMILAR 거절 outbox가 남고 story는 그대로다")
    fun rejectSimilarArticles() = runBlocking {
        val story = seedStory(
            article(newsId = newsId(1), embedding = embedding(1f, 0f)),
            article(newsId = newsId(2), embedding = unitEmbedding(0.75f, 0.25f))
        )

        val result = service().handle(command(story.id, listOf(newsId(2))))

        assertNull(result.newStoryId)
        assertEquals(0, result.movedArticleCount)
        assertEquals(mapOf(SplitRejectionReason.TOO_SIMILAR to 1), result.rejectedArticleCounts)
        assertFalse(result.replayed)
        assertEquals(story.version, store.stories.getValue(story.id).version)
        assertEquals(1, store.stories.size)
        assertTrue(store.splitCalls.isEmpty())
        assertEquals(setOf(REQUEST_ID), store.processedRequestIds)

        val outbox = store.outboxes.single()
        assertEquals(StoryOutboxEventType.SPLIT_REJECTED, outbox.eventType)
        val event = serializer.serialized.single() as StorySplitRejectedEvent
        assertEquals(REQUEST_ID, event.requestId)
        assertEquals(story.id.value, event.storyId)
        assertEquals(listOf(newsId(2).value), event.newsIds)
        assertEquals(SplitRejectionReason.TOO_SIMILAR, event.reason)
        assertEquals(NOW, event.rejectedAt)
    }

    @Test
    @DisplayName("없는 story의 요청은 전부 NOT_IN_STORY로 거절한다")
    fun rejectMissingStory() = runBlocking {
        val storyId = StoryId.newId()

        val result = service().handle(command(storyId, listOf(newsId(1), newsId(2))))

        assertEquals(mapOf(SplitRejectionReason.NOT_IN_STORY to 2), result.rejectedArticleCounts)
        val event = serializer.serialized.single() as StorySplitRejectedEvent
        assertEquals(storyId.value, event.storyId)
        assertEquals(SplitRejectionReason.NOT_IN_STORY, event.reason)
        assertEquals(listOf(newsId(1).value, newsId(2).value), event.newsIds)
        assertEquals(setOf(REQUEST_ID), store.processedRequestIds)
    }

    @Test
    @DisplayName("닫힌 story의 요청은 STORY_CLOSED로 거절한다")
    fun rejectClosedStory() = runBlocking {
        val story = seedStory(
            article(newsId = newsId(1), embedding = embedding(1f, 0f)),
            article(newsId = newsId(2), embedding = embedding(0f, 1f))
        )
        store.stories[story.id] = story.close(NOW)

        val result = service().handle(command(story.id, listOf(newsId(2))))

        assertEquals(mapOf(SplitRejectionReason.STORY_CLOSED to 1), result.rejectedArticleCounts)
        assertEquals(SplitRejectionReason.STORY_CLOSED, rejectedEvents().single().reason)
        assertTrue(store.splitCalls.isEmpty())
    }

    @Test
    @DisplayName("흡수된 story의 요청은 흡수한 story에서 판정하지 않고 STORY_MERGED로 거절한다")
    fun rejectMergedStory() = runBlocking {
        val survivor = seedStory(article(newsId = newsId(1), embedding = embedding(1f, 0f)))
        val merged = seedStory(article(newsId = newsId(2), embedding = embedding(0f, 1f)))
        store.stories[merged.id] = merged.mergeInto(survivor, NOW)
        store.stories[survivor.id] = survivor.absorb(merged, NOW)
        store.reassign(from = merged.id, to = survivor.id)

        val result = service().handle(command(merged.id, listOf(newsId(2))))

        assertEquals(mapOf(SplitRejectionReason.STORY_MERGED to 1), result.rejectedArticleCounts)
        val event = rejectedEvents().single()
        assertEquals(merged.id.value, event.storyId)
        assertEquals(SplitRejectionReason.STORY_MERGED, event.reason)
        assertEquals(2, store.stories.getValue(survivor.id).articleCount)
        assertTrue(store.splitCalls.isEmpty())
    }

    @Test
    @DisplayName("autoSplitDisabled story의 요청은 AUTO_SPLIT_DISABLED로 거절한다")
    fun rejectAutoSplitDisabledStory() = runBlocking {
        val target = seedStory(article(newsId = newsId(1), embedding = embedding(1f, 0f)))
        val source = seedStory(article(newsId = newsId(2), embedding = embedding(0f, 1f)))
        store.stories[source.id] = source.mergeInto(target, NOW)
        store.stories[target.id] = target.absorbByOperator(source, NOW)
        store.reassign(from = source.id, to = target.id)

        val result = service().handle(command(target.id, listOf(newsId(2))))

        assertEquals(mapOf(SplitRejectionReason.AUTO_SPLIT_DISABLED to 1), result.rejectedArticleCounts)
        assertEquals(SplitRejectionReason.AUTO_SPLIT_DISABLED, rejectedEvents().single().reason)
        assertTrue(store.splitCalls.isEmpty())
    }

    @Test
    @DisplayName("story의 기사 전부를 떼는 요청은 ALL_ARTICLES로 거절한다")
    fun rejectAllArticles() = runBlocking {
        val story = seedStory(
            article(newsId = newsId(1), embedding = embedding(1f, 0f)),
            article(newsId = newsId(2), embedding = embedding(0f, 1f))
        )

        val result = service().handle(command(story.id, listOf(newsId(1), newsId(2))))

        assertEquals(mapOf(SplitRejectionReason.ALL_ARTICLES to 2), result.rejectedArticleCounts)
        assertEquals(SplitRejectionReason.ALL_ARTICLES, rejectedEvents().single().reason)
        assertTrue(store.splitCalls.isEmpty())
    }

    @Test
    @DisplayName("일부 기사가 그 story에 없으면 NOT_IN_STORY 거절과 나머지의 분리가 한 번의 쓰기에 함께 남는다")
    fun splitWithNotInStoryRejection() = runBlocking {
        val story = seedStory(
            article(newsId = newsId(1), embedding = embedding(1f, 0f)),
            article(newsId = newsId(2), embedding = embedding(0f, 1f))
        )

        val result = service().handle(command(story.id, listOf(newsId(2), newsId(9))))

        assertEquals(1, result.movedArticleCount)
        assertEquals(mapOf(SplitRejectionReason.NOT_IN_STORY to 1), result.rejectedArticleCounts)
        assertEquals(1, store.splitCalls.size)
        assertTrue(store.rejectSplitCalls.isEmpty())
        assertEquals(
            listOf(StoryOutboxEventType.SPLIT, StoryOutboxEventType.SPLIT_REJECTED),
            store.outboxes.map { it.eventType }
        )
        assertEquals(listOf(newsId(2).value), splitEvents().single().newsIds)
        val rejected = rejectedEvents().single()
        assertEquals(SplitRejectionReason.NOT_IN_STORY, rejected.reason)
        assertEquals(listOf(newsId(9).value), rejected.newsIds)
        assertEquals(story.id.value, rejected.storyId)
    }

    @Test
    @DisplayName("일부 기사가 그 story에 없고 나머지도 거절이면 사유마다 거절 outbox가 한 번의 쓰기에 남는다")
    fun rejectWithTwoReasons() = runBlocking {
        val story = seedStory(
            article(newsId = newsId(1), embedding = embedding(1f, 0f)),
            article(newsId = newsId(2), embedding = unitEmbedding(0.75f, 0.25f))
        )

        val result = service().handle(command(story.id, listOf(newsId(2), newsId(9))))

        assertEquals(
            mapOf(SplitRejectionReason.NOT_IN_STORY to 1, SplitRejectionReason.TOO_SIMILAR to 1),
            result.rejectedArticleCounts
        )
        assertEquals(listOf(REQUEST_ID), store.rejectSplitCalls)
        assertEquals(2, store.outboxes.size)
        assertEquals(2, store.outboxes.map { it.eventKey }.toSet().size)
        assertEquals(
            mapOf(
                SplitRejectionReason.NOT_IN_STORY to listOf(newsId(9).value),
                SplitRejectionReason.TOO_SIMILAR to listOf(newsId(2).value)
            ),
            rejectedEvents().associate { it.reason to it.newsIds }
        )
    }

    @Test
    @DisplayName("요청의 모든 newsId가 outbox의 이벤트들에 한 번씩만 나온다")
    fun answerEveryRequestedNewsIdOnce() = runBlocking {
        val story = seedStory(
            article(newsId = newsId(1), embedding = embedding(1f, 0f)),
            article(newsId = newsId(2), embedding = embedding(0f, 1f)),
            article(newsId = newsId(3), embedding = embedding(0f, 1f))
        )
        val requested = listOf(newsId(2), newsId(3), newsId(8), newsId(9), newsId(2))

        service().handle(HandleSplitRequestCommand(REQUEST_ID, story.id, requested))

        val answered = splitEvents().flatMap { it.newsIds } + rejectedEvents().flatMap { it.newsIds }
        assertEquals(requested.toSet().map { it.value }.sorted(), answered.sorted())
        assertEquals(store.outboxes.size, serializer.serialized.size)
    }

    @Test
    @DisplayName("같은 requestId의 분리를 두 번 처리하면 두 번째는 replayed이고 story와 outbox가 늘지 않는다")
    fun replaySplitRequest() = runBlocking {
        val story = seedStory(
            article(newsId = newsId(1), embedding = embedding(1f, 0f)),
            article(newsId = newsId(2), embedding = embedding(1f, 0f)),
            article(newsId = newsId(3), embedding = embedding(0f, 1f)),
            article(newsId = newsId(4), embedding = embedding(0f, 1f))
        )
        service().handle(command(story.id, listOf(newsId(3))))
        val storiesAfterFirst = store.stories.toMap()

        val second = service().handle(command(story.id, listOf(newsId(4))))

        assertTrue(second.replayed)
        assertNull(second.newStoryId)
        assertEquals(0, second.movedArticleCount)
        assertTrue(second.rejectedArticleCounts.isEmpty())
        assertEquals(storiesAfterFirst, store.stories)
        assertEquals(story.id, store.articles.getValue(newsId(4)).storyId)
        assertEquals(1, store.outboxes.size)
    }

    @Test
    @DisplayName("같은 requestId의 거절을 두 번 처리하면 두 번째는 replayed이고 outbox가 늘지 않는다")
    fun replayRejectedRequest() = runBlocking {
        val story = seedStory(
            article(newsId = newsId(1), embedding = embedding(1f, 0f)),
            article(newsId = newsId(2), embedding = unitEmbedding(0.75f, 0.25f))
        )
        service().handle(command(story.id, listOf(newsId(2))))

        val second = service().handle(command(story.id, listOf(newsId(2))))

        assertTrue(second.replayed)
        assertTrue(second.rejectedArticleCounts.isEmpty())
        assertEquals(1, store.outboxes.size)
        assertEquals(1, store.stories.size)
    }

    @Test
    @DisplayName("분리하는 사이 story가 바뀌면 예외이고 아무것도 남지 않는다")
    fun reportConflictOnVersionChange() = runBlocking {
        val story = seedStory(
            article(newsId = newsId(1), embedding = embedding(1f, 0f)),
            article(newsId = newsId(2), embedding = embedding(0f, 1f))
        )
        store.beforeWrite = { store.stories[story.id] = story.attach(article(newsId = newsId(5), storyId = story.id), NOW) }

        val conflict = assertFailsWith<StoryOperationException> {
            service().handle(command(story.id, listOf(newsId(2))))
        }

        assertEquals(StoryOperationErrorCode.REORGANIZE_CONFLICT, conflict.errorCode)
        assertEquals(1, store.stories.size)
        assertEquals(story.id, store.articles.getValue(newsId(2)).storyId)
        assertTrue(store.outboxes.isEmpty())
        assertTrue(store.processedRequestIds.isEmpty())
        assertEquals(story.id, index.points.getValue(newsId(2)).storyId)
    }

    @Test
    @DisplayName("강제한 STORY_CHANGED 결과도 예외다")
    fun reportConflictOnForcedOutcome() = runBlocking {
        val story = seedStory(
            article(newsId = newsId(1), embedding = embedding(1f, 0f)),
            article(newsId = newsId(2), embedding = embedding(0f, 1f))
        )
        store.splitOutcomes += ReorganizeOutcome.STORY_CHANGED

        val conflict = assertFailsWith<StoryOperationException> {
            service().handle(command(story.id, listOf(newsId(2))))
        }

        assertEquals(StoryOperationErrorCode.REORGANIZE_CONFLICT, conflict.errorCode)
    }

    private fun service(): HandleSplitRequestService {
        return HandleSplitRequestService(
            storyPersistencePort = store,
            storyArticlePersistencePort = store,
            reorganizePersistencePort = store,
            splitWriter = StorySplitWriter(
                reorganizePersistencePort = store,
                candidateIndexPort = index,
                eventSerializer = serializer
            ),
            eventSerializer = serializer,
            assemblyPolicy = assemblyPolicy(),
            clock = StoryTestFixture.CLOCK
        )
    }

    private fun command(storyId: StoryId, newsIds: List<NewsId>): HandleSplitRequestCommand {
        return HandleSplitRequestCommand(requestId = REQUEST_ID, storyId = storyId, newsIds = newsIds)
    }

    private fun splitEvents(): List<StorySplitEvent> = serializer.serialized.filterIsInstance<StorySplitEvent>()

    private fun rejectedEvents(): List<StorySplitRejectedEvent> = serializer.serialized.filterIsInstance<StorySplitRejectedEvent>()

    /**
     * 주어진 기사들로 story 하나를 저장소와 색인에 심는다.
     */
    private suspend fun seedStory(vararg seeds: StoryArticle): Story {
        val storyId = StoryId.newId()
        val articles = seeds.map { it.reassign(storyId) }
        val openedAt = NOW.minus(Duration.ofHours(3))
        val story = articles.drop(1).fold(Story.open(articles.first(), openedAt)) { acc, article -> acc.attach(article, openedAt) }
        store.seed(story, *articles.toTypedArray())
        index.upsert(articles.map { IndexedArticle.from(it) })

        return story
    }

    private companion object {
        const val REQUEST_ID = "request-1"
    }
}
