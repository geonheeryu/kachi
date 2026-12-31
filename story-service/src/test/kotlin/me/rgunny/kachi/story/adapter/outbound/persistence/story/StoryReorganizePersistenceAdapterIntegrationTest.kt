package me.rgunny.kachi.story.adapter.outbound.persistence.story

import java.time.Duration
import java.util.UUID
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlinx.coroutines.runBlocking
import me.rgunny.kachi.story.adapter.outbound.persistence.PersistenceAdapterIntegrationTest
import me.rgunny.kachi.story.application.port.outbound.story.model.ReorganizeOutcome
import me.rgunny.kachi.story.domain.NewsId
import me.rgunny.kachi.story.domain.Story
import me.rgunny.kachi.story.domain.StoryArticle
import me.rgunny.kachi.story.domain.StoryId
import me.rgunny.kachi.story.domain.StoryStatus
import me.rgunny.kachi.story.domain.outbox.StoryOutbox
import me.rgunny.kachi.story.domain.outbox.StoryOutboxEventType
import me.rgunny.kachi.story.fixture.StoryTestFixture
import me.rgunny.kachi.story.support.StoryOutboxCollection
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.dao.DuplicateKeyException
import org.springframework.data.mongodb.core.ReactiveMongoTemplate

@DisplayName("StoryReorganizePersistenceAdapter 통합 테스트")
class StoryReorganizePersistenceAdapterIntegrationTest : PersistenceAdapterIntegrationTest() {

    @Autowired
    private lateinit var adapter: StoryReorganizePersistenceAdapter

    @Autowired
    private lateinit var assemblyAdapter: StoryAssemblyPersistenceAdapter

    @Autowired
    private lateinit var storyAdapter: StoryPersistenceAdapter

    @Autowired
    private lateinit var articleAdapter: StoryArticlePersistenceAdapter

    @Autowired
    private lateinit var mongoTemplate: ReactiveMongoTemplate

    private val now = StoryTestFixture.NOW
    private val outboxCollection by lazy { StoryOutboxCollection(mongoTemplate) }

    @BeforeEach
    fun cleanUp() {
        mongoTemplate.remove(StoryMongoDocument::class.java).all().block()
        mongoTemplate.remove(StoryArticleMongoDocument::class.java).all().block()
        mongoTemplate.remove(StorySplitRequestMongoDocument::class.java).all().block()
        outboxCollection.clear()
    }

    @Test
    @DisplayName("두 story 전이·기사 이전·outbox를 함께 쓴다")
    fun mergeWritesAllTogether() = runBlocking {
        val target = openedStory()
        val source = openedStory()
        val absorbed = target.absorb(source, now)
        val merged = source.mergeInto(target, now)

        val outcome = adapter.merge(absorbed, merged, expectedTargetVersion = 0, expectedSourceVersion = 0, outbox = outboxFor(merged))

        assertEquals(ReorganizeOutcome.REORGANIZED, outcome)
        val storedTarget = assertNotNull(storyAdapter.findById(target.id))
        assertEquals(1, storedTarget.version)
        assertEquals(2, storedTarget.articleCount)
        val storedSource = assertNotNull(storyAdapter.findById(source.id))
        assertEquals(StoryStatus.CLOSED, storedSource.status)
        assertEquals(target.id, storedSource.mergedInto)
        assertEquals(2, articleAdapter.findByStory(target.id).size)
        assertEquals(0, articleAdapter.findByStory(source.id).size)
        assertEquals(listOf(mergedEventKey(merged)), outboxCollection.findAll().map { it.eventKey })
    }

    @Test
    @DisplayName("target version이 어긋나면 STORY_CHANGED이고 아무것도 남지 않는다")
    fun rejectWhenTargetChanged() = runBlocking {
        val target = openedStory()
        val source = openedStory()
        val merged = source.mergeInto(target, now)

        val outcome = adapter.merge(target.absorb(source, now), merged, expectedTargetVersion = 7, expectedSourceVersion = 0, outbox = outboxFor(merged))

        assertEquals(ReorganizeOutcome.STORY_CHANGED, outcome)
        assertUnchanged(target, source)
    }

    @Test
    @DisplayName("source version이 어긋나면 앞선 target 전이도 되돌린다")
    fun rollbackTargetWhenSourceChanged() = runBlocking {
        val target = openedStory()
        val source = openedStory()
        val merged = source.mergeInto(target, now)

        val outcome = adapter.merge(target.absorb(source, now), merged, expectedTargetVersion = 0, expectedSourceVersion = 7, outbox = outboxFor(merged))

        assertEquals(ReorganizeOutcome.STORY_CHANGED, outcome)
        assertUnchanged(target, source)
    }

    @Test
    @DisplayName("같은 병합의 outbox 행이 이미 있으면 전이와 기사 이전도 되돌린다")
    fun rollbackWhenOutboxDuplicated() = runBlocking {
        val target = openedStory()
        val source = openedStory()
        val merged = source.mergeInto(target, now)
        outboxCollection.insert(outboxFor(merged))

        val outcome = adapter.merge(target.absorb(source, now), merged, expectedTargetVersion = 0, expectedSourceVersion = 0, outbox = outboxFor(merged))

        assertEquals(ReorganizeOutcome.STORY_CHANGED, outcome)
        assertUnchanged(target, source)
    }

    @Test
    @DisplayName("분리는 두 story·기사 소속·outbox 행 여럿·requestId 기록을 함께 남긴다")
    fun splitWritesAllTogether() = runBlocking {
        val (story, first, second) = openedStoryWithTwoArticles()
        val newStoryId = StoryId.newId()
        val moved = second.reassign(newStoryId)
        val newStory = Story.open(moved, now, parentStoryId = story.id).recomposeAfterAutoSplit(listOf(moved), story.id, now)
        val original = story.recomposeAfterAutoSplit(listOf(first), newStoryId, now)
        val outboxes = listOf(splitOutbox(story.id, newStoryId), rejectedOutbox(story.id, REQUEST_ID))

        val outcome = adapter.split(
            original = original,
            expectedVersion = story.version,
            newStory = newStory,
            movedNewsIds = listOf(second.newsId),
            outboxes = outboxes,
            requestId = REQUEST_ID
        )

        assertEquals(ReorganizeOutcome.REORGANIZED, outcome)
        val storedOriginal = assertNotNull(storyAdapter.findById(story.id))
        assertEquals(original.version, storedOriginal.version)
        assertEquals(1, storedOriginal.articleCount)
        assertEquals(setOf(newStoryId), storedOriginal.noMergeWith)
        val storedNew = assertNotNull(storyAdapter.findById(newStoryId))
        assertEquals(StoryStatus.OPEN, storedNew.status)
        assertEquals(story.id, storedNew.parentStoryId)
        assertEquals(setOf(story.id), storedNew.noMergeWith)
        assertEquals(listOf(first.newsId), articleAdapter.findByStory(story.id).map { it.newsId })
        assertEquals(listOf(second.newsId), articleAdapter.findByStory(newStoryId).map { it.newsId })
        assertEquals(outboxes.map { it.eventKey }.toSet(), outboxCollection.findAll().map { it.eventKey }.toSet())
        assertEquals(listOf(REQUEST_ID), processedRequestIds())
    }

    @Test
    @DisplayName("같은 requestId의 두 번째 분리는 REQUEST_ALREADY_PROCESSED이고 문서가 하나도 바뀌지 않는다")
    fun rejectSplitOfProcessedRequest() = runBlocking {
        val (story, first, second) = openedStoryWithTwoArticles()
        val newStoryId = StoryId.newId()
        val original = story.recompose(listOf(first), now)
        adapter.split(
            original = original,
            expectedVersion = story.version,
            newStory = Story.open(second.reassign(newStoryId), now, parentStoryId = story.id),
            movedNewsIds = listOf(second.newsId),
            outboxes = listOf(splitOutbox(story.id, newStoryId)),
            requestId = REQUEST_ID
        )
        val staleNewStoryId = StoryId.newId()
        val currentNewStoryId = StoryId.newId()

        val withStaleVersion = adapter.split(
            original = original,
            expectedVersion = story.version,
            newStory = Story.open(second.reassign(staleNewStoryId), now, parentStoryId = story.id),
            movedNewsIds = listOf(second.newsId),
            outboxes = listOf(splitOutbox(story.id, staleNewStoryId)),
            requestId = REQUEST_ID
        )
        val withCurrentVersion = adapter.split(
            original = original.recompose(listOf(first), now),
            expectedVersion = original.version,
            newStory = Story.open(first.reassign(currentNewStoryId), now, parentStoryId = story.id),
            movedNewsIds = listOf(first.newsId),
            outboxes = listOf(splitOutbox(story.id, currentNewStoryId)),
            requestId = REQUEST_ID
        )

        assertEquals(ReorganizeOutcome.REQUEST_ALREADY_PROCESSED, withStaleVersion)
        assertEquals(ReorganizeOutcome.REQUEST_ALREADY_PROCESSED, withCurrentVersion)
        assertEquals(original.version, storyAdapter.findById(story.id)?.version)
        assertNull(storyAdapter.findById(staleNewStoryId))
        assertNull(storyAdapter.findById(currentNewStoryId))
        assertEquals(listOf(first.newsId), articleAdapter.findByStory(story.id).map { it.newsId })
        assertEquals(listOf(second.newsId), articleAdapter.findByStory(newStoryId).map { it.newsId })
        assertEquals(listOf(splitEventKey(story.id, newStoryId)), outboxCollection.findAll().map { it.eventKey })
        assertEquals(listOf(REQUEST_ID), processedRequestIds())
    }

    @Test
    @DisplayName("원 story version이 어긋난 분리는 STORY_CHANGED이고 requestId 기록과 outbox 행이 남지 않는다")
    fun rollbackSplitWhenOriginalChanged() = runBlocking {
        val (story, first, second) = openedStoryWithTwoArticles()
        val newStoryId = StoryId.newId()
        val original = story.recompose(listOf(first), now)
        val newStory = Story.open(second.reassign(newStoryId), now, parentStoryId = story.id)
        val outboxes = listOf(splitOutbox(story.id, newStoryId))

        val outcome = adapter.split(
            original = original,
            expectedVersion = 7,
            newStory = newStory,
            movedNewsIds = listOf(second.newsId),
            outboxes = outboxes,
            requestId = REQUEST_ID
        )

        assertEquals(ReorganizeOutcome.STORY_CHANGED, outcome)
        assertEquals(story.version, storyAdapter.findById(story.id)?.version)
        assertNull(storyAdapter.findById(newStoryId))
        assertEquals(2, articleAdapter.findByStory(story.id).size)
        assertEquals(emptyList(), outboxCollection.findAll())
        assertEquals(emptyList(), processedRequestIds())
        assertEquals(
            ReorganizeOutcome.REORGANIZED,
            adapter.split(original, story.version, newStory, listOf(second.newsId), outboxes, REQUEST_ID)
        )
    }

    @Test
    @DisplayName("requestId가 null인 분리는 requestId 기록 없이 outbox 행을 남긴다")
    fun splitWithoutRequestId() = runBlocking {
        val (story, first, second) = openedStoryWithTwoArticles()
        val newStoryId = StoryId.newId()

        val outcome = adapter.split(
            original = story.recompose(listOf(first), now),
            expectedVersion = story.version,
            newStory = Story.open(second.reassign(newStoryId), now, parentStoryId = story.id),
            movedNewsIds = listOf(second.newsId),
            outboxes = listOf(splitOutbox(story.id, newStoryId)),
            requestId = null
        )

        assertEquals(ReorganizeOutcome.REORGANIZED, outcome)
        assertNotNull(storyAdapter.findById(newStoryId))
        assertEquals(listOf(second.newsId), articleAdapter.findByStory(newStoryId).map { it.newsId })
        assertEquals(listOf(splitEventKey(story.id, newStoryId)), outboxCollection.findAll().map { it.eventKey })
        assertEquals(emptyList(), processedRequestIds())
    }

    @Test
    @DisplayName("분리의 outbox unique 충돌은 예외이고 requestId 기록과 story 변경이 남지 않는다")
    fun rollbackSplitWhenOutboxDuplicated() {
        runBlocking {
            val (story, first, second) = openedStoryWithTwoArticles()
            val newStoryId = StoryId.newId()
            outboxCollection.insert(splitOutbox(story.id, newStoryId))

            assertFailsWith<DuplicateKeyException> {
                adapter.split(
                    original = story.recompose(listOf(first), now),
                    expectedVersion = story.version,
                    newStory = Story.open(second.reassign(newStoryId), now, parentStoryId = story.id),
                    movedNewsIds = listOf(second.newsId),
                    outboxes = listOf(splitOutbox(story.id, newStoryId)),
                    requestId = REQUEST_ID
                )
            }

            assertEquals(story.version, storyAdapter.findById(story.id)?.version)
            assertNull(storyAdapter.findById(newStoryId))
            assertEquals(2, articleAdapter.findByStory(story.id).size)
            assertEquals(emptyList(), processedRequestIds())
        }
    }

    @Test
    @DisplayName("거절 기록은 requestId 기록과 outbox 행을 함께 남긴다")
    fun rejectSplitWritesAllTogether() = runBlocking {
        val storyId = StoryId.newId()
        val outboxes = listOf(rejectedOutbox(storyId, REQUEST_ID, "TOO_SIMILAR"), rejectedOutbox(storyId, REQUEST_ID, "NOT_IN_STORY"))

        val outcome = adapter.rejectSplit(REQUEST_ID, outboxes)

        assertEquals(ReorganizeOutcome.REORGANIZED, outcome)
        assertEquals(outboxes.map { it.eventKey }.toSet(), outboxCollection.findAll().map { it.eventKey }.toSet())
        assertEquals(listOf(REQUEST_ID), processedRequestIds())
    }

    @Test
    @DisplayName("같은 requestId의 두 번째 거절 기록은 REQUEST_ALREADY_PROCESSED이고 outbox 행이 늘지 않는다")
    fun rejectSplitOfProcessedRequestTwice() = runBlocking {
        val storyId = StoryId.newId()
        adapter.rejectSplit(REQUEST_ID, listOf(rejectedOutbox(storyId, REQUEST_ID, "TOO_SIMILAR")))

        val outcome = adapter.rejectSplit(REQUEST_ID, listOf(rejectedOutbox(storyId, REQUEST_ID, "NOT_IN_STORY")))

        assertEquals(ReorganizeOutcome.REQUEST_ALREADY_PROCESSED, outcome)
        assertEquals(listOf(rejectedEventKey(REQUEST_ID, "TOO_SIMILAR")), outboxCollection.findAll().map { it.eventKey })
        assertEquals(listOf(REQUEST_ID), processedRequestIds())
    }

    @Test
    @DisplayName("requestId 기록 없이 같은 eventKey의 outbox 행만 있으면 REQUEST_ALREADY_PROCESSED이고 아무것도 늘지 않는다")
    fun rejectSplitWhenOutboxDuplicated() = runBlocking {
        val storyId = StoryId.newId()
        outboxCollection.insert(rejectedOutbox(storyId, REQUEST_ID, "TOO_SIMILAR"))

        val outcome = adapter.rejectSplit(
            REQUEST_ID,
            listOf(rejectedOutbox(storyId, REQUEST_ID, "NOT_IN_STORY"), rejectedOutbox(storyId, REQUEST_ID, "TOO_SIMILAR"))
        )

        assertEquals(ReorganizeOutcome.REQUEST_ALREADY_PROCESSED, outcome)
        assertEquals(listOf(rejectedEventKey(REQUEST_ID, "TOO_SIMILAR")), outboxCollection.findAll().map { it.eventKey })
        assertEquals(emptyList(), processedRequestIds())
    }

    @Test
    @DisplayName("story_split_requests의 처리 시각에 30일 TTL index가 만들어진다")
    fun createTtlIndex() {
        val index = mongoTemplate.indexOps(StorySplitRequestMongoDocument::class.java)
            .indexInfo
            .collectList()
            .block()
            .orEmpty()
            .single { it.name == StorySplitRequestMongoDocument.TTL_INDEX_NAME }

        assertEquals(listOf("processedAt"), index.indexFields.map { it.key })
        assertEquals(Duration.ofDays(30), index.expireAfter.orElse(null))
    }

    /** 두 story와 기사 소속이 병합 전 그대로인지 확인하는 함수. */
    private suspend fun assertUnchanged(target: Story, source: Story) {
        assertEquals(0, storyAdapter.findById(target.id)?.version)
        assertEquals(StoryStatus.OPEN, storyAdapter.findById(source.id)?.status)
        assertNull(storyAdapter.findById(source.id)?.mergedInto)
        assertEquals(1, articleAdapter.findByStory(target.id).size)
        assertEquals(1, articleAdapter.findByStory(source.id).size)
    }

    private suspend fun openedStory(): Story {
        val first: StoryArticle = StoryTestFixture.article(newsId = NewsId.of(UUID.randomUUID()), storyId = StoryId.newId())
        val story = Story.open(first, now)
        val outbox = StoryTestFixture.outbox(
            eventKey = "${story.id.value}:${first.newsId.value}",
            partitionKey = story.id.value.toString()
        )
        assemblyAdapter.openStory(story, first, outbox)
        outboxCollection.clear()

        return story
    }

    /**
     * 기사 둘이 붙은 story 하나를 저장하는 함수.
     */
    private suspend fun openedStoryWithTwoArticles(): Triple<Story, StoryArticle, StoryArticle> {
        val storyId = StoryId.newId()
        val first = StoryTestFixture.article(newsId = NewsId.of(UUID.randomUUID()), storyId = storyId)
        val second = StoryTestFixture.article(newsId = NewsId.of(UUID.randomUUID()), storyId = storyId)
        val opened = Story.open(first, now)
        assemblyAdapter.openStory(opened, first, outboxKeyed(storyId, first))
        val attached = opened.attach(second, now)
        assemblyAdapter.attach(second, attached, expectedVersion = opened.version, outbox = outboxKeyed(storyId, second))
        outboxCollection.clear()

        return Triple(attached, first, second)
    }

    private fun outboxKeyed(storyId: StoryId, article: StoryArticle): StoryOutbox {
        return StoryTestFixture.outbox(
            eventKey = "${storyId.value}:${article.newsId.value}",
            partitionKey = storyId.value.toString()
        )
    }

    private fun outboxFor(merged: Story): StoryOutbox {
        return StoryTestFixture.outbox(
            eventType = StoryOutboxEventType.MERGED,
            eventKey = mergedEventKey(merged),
            partitionKey = merged.mergedInto!!.value.toString()
        )
    }

    private fun mergedEventKey(merged: Story): String {
        return "${merged.id.value}>${merged.mergedInto!!.value}"
    }

    private fun splitOutbox(storyId: StoryId, newStoryId: StoryId): StoryOutbox {
        return StoryTestFixture.outbox(
            eventType = StoryOutboxEventType.SPLIT,
            eventKey = splitEventKey(storyId, newStoryId),
            partitionKey = storyId.value.toString()
        )
    }

    private fun splitEventKey(storyId: StoryId, newStoryId: StoryId): String {
        return "split:${storyId.value}:${newStoryId.value}"
    }

    private fun rejectedOutbox(storyId: StoryId, requestId: String, reason: String = "TOO_SIMILAR"): StoryOutbox {
        return StoryTestFixture.outbox(
            eventType = StoryOutboxEventType.SPLIT_REJECTED,
            eventKey = rejectedEventKey(requestId, reason),
            partitionKey = storyId.value.toString()
        )
    }

    private fun rejectedEventKey(requestId: String, reason: String): String {
        return "split-rejected:$requestId:$reason"
    }

    /** `story_split_requests`에 기록된 requestId를 전부 읽는 함수. */
    private fun processedRequestIds(): List<String> {
        return mongoTemplate.findAll(StorySplitRequestMongoDocument::class.java)
            .collectList()
            .block()
            .orEmpty()
            .map { it.id }
    }

    private companion object {
        const val REQUEST_ID = "split-request-1"
    }
}
