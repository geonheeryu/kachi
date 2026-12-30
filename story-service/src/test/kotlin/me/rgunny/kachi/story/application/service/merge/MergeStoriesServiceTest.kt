package me.rgunny.kachi.story.application.service.merge

import java.time.Duration
import java.time.Instant
import java.util.UUID
import kotlin.math.sqrt
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.runBlocking
import me.rgunny.kachi.story.application.exception.StoryOperationErrorCode
import me.rgunny.kachi.story.application.exception.StoryOperationException
import me.rgunny.kachi.story.application.port.inbound.merge.model.MergeStoryPairCommand
import me.rgunny.kachi.story.application.port.outbound.candidateindex.CandidateIndexPort
import me.rgunny.kachi.story.application.port.outbound.candidateindex.model.IndexedArticle
import me.rgunny.kachi.story.application.port.outbound.outbox.model.StoryMergedEvent
import me.rgunny.kachi.story.application.port.outbound.story.model.ReorganizeOutcome
import me.rgunny.kachi.story.application.service.assembly.AssemblyPolicy
import me.rgunny.kachi.story.domain.Embedding
import me.rgunny.kachi.story.domain.NewsId
import me.rgunny.kachi.story.domain.Story
import me.rgunny.kachi.story.domain.StoryId
import me.rgunny.kachi.story.domain.StoryStatus
import me.rgunny.kachi.story.domain.outbox.StoryOutboxEventType
import me.rgunny.kachi.story.fake.FakeStoryOutboxEventSerializer
import me.rgunny.kachi.story.fake.InMemoryCandidateIndexPort
import me.rgunny.kachi.story.fake.InMemoryStoryStore
import me.rgunny.kachi.story.fixture.StoryTestFixture
import me.rgunny.kachi.story.fixture.StoryTestFixture.NOW
import me.rgunny.kachi.story.fixture.StoryTestFixture.article
import me.rgunny.kachi.story.fixture.StoryTestFixture.assemblyPolicy
import me.rgunny.kachi.story.fixture.StoryTestFixture.unitEmbedding
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test

/**
 * 병합 규칙을 fake 포트로 검증한다.
 *
 * 기사 임베딩은 단위 벡터다.
 * 기준 벡터는 (1, 0)이고 가까운 story의 벡터는 그것과의 코사인이 약 0.949다.
 */
@DisplayName("MergeStoriesService")
class MergeStoriesServiceTest {
    private val store = InMemoryStoryStore()
    private val index = InMemoryCandidateIndexPort()
    private val serializer = FakeStoryOutboxEventSerializer()

    /** 기준 벡터. */
    private val base: Embedding = unitEmbedding(1f, 0f)

    /** 코사인 약 0.949. θ_high 위. */
    private val near: Embedding = unitEmbedding(0.75f, 0.25f)

    /** 코사인 약 0.650. θ_high 아래. */
    private val far: Embedding = unitEmbedding(0.65f, 0.76f)

    @Test
    @DisplayName("가까운 두 OPEN story를 합치고 먼저 연 쪽이 살아남는다")
    fun mergeCloseStoriesIntoEarlierOpened() = runBlocking {
        val older = seedStory(base, openedAt = NOW.minus(Duration.ofHours(2)))
        val newer = seedStory(near, openedAt = NOW.minus(Duration.ofHours(1)))

        val result = service().mergeOpenStories()

        assertEquals(2, result.scannedCount)
        assertEquals(1, result.mergedCount)
        assertEquals(0, result.conflictedCount)

        val survivor = store.stories.getValue(older.id)
        assertEquals(StoryStatus.OPEN, survivor.status)
        assertEquals(2, survivor.articleCount)
        assertEquals(older.version + 1, survivor.version)

        val merged = store.stories.getValue(newer.id)
        assertEquals(StoryStatus.CLOSED, merged.status)
        assertEquals(older.id, merged.mergedInto)
        assertEquals(NOW, merged.closedAt)
        assertTrue(store.articles.values.all { it.storyId == older.id })
        assertTrue(index.points.values.all { it.storyId == older.id })
    }

    @Test
    @DisplayName("병합 outbox 행은 MERGED 이벤트이고 payload는 serializer 결과다")
    fun writeMergedOutboxRow() = runBlocking {
        val older = seedStory(base, openedAt = NOW.minus(Duration.ofHours(2)))
        val newer = seedStory(near, openedAt = NOW.minus(Duration.ofHours(1)))

        service().mergeOpenStories()

        val outbox = store.outboxes.single()
        assertEquals(StoryOutboxEventType.MERGED, outbox.eventType)
        assertEquals("${newer.id.value}>${older.id.value}", outbox.eventKey)
        assertEquals(older.id.value.toString(), outbox.partitionKey)
        val event = serializer.serialized.single() as StoryMergedEvent
        assertEquals(older.id.value, event.storyId)
        assertEquals(newer.id.value, event.mergedStoryId)
        assertEquals(NOW, event.mergedAt)
        assertEquals(FakeStoryOutboxEventSerializer.payloadOf(event), outbox.payload)
    }

    @Test
    @DisplayName("openedAt 동률이면 id 문자열이 작은 쪽이 살아남는다")
    fun tieBreakBySmallerIdString() = runBlocking {
        val openedAt = NOW.minus(Duration.ofHours(1))
        val smaller = seedStory(base, openedAt = openedAt, storyId = SMALLER_STORY_ID)
        val larger = seedStory(near, openedAt = openedAt, storyId = LARGER_STORY_ID)

        val result = service().mergeOpenStories()

        assertEquals(1, result.mergedCount)
        assertEquals(StoryStatus.OPEN, store.stories.getValue(smaller.id).status)
        assertEquals(smaller.id, store.stories.getValue(larger.id).mergedInto)
    }

    @Test
    @DisplayName("기사 쌍 평균 코사인이 정확히 θ_high인 쌍은 합친다")
    fun mergeAtExactThetaHigh() = runBlocking {
        val older = seedStory(unitEmbedding(1f, 0f), unitEmbedding(0f, 1f), openedAt = NOW.minus(Duration.ofHours(2)))
        val newer = seedStory(unitEmbedding(1f, 1f), openedAt = NOW.minus(Duration.ofHours(1)))
        val thetaHigh = older.centroid.meanPairCosine(newer.centroid)
        assertEquals(1.0 / sqrt(2.0), thetaHigh, 1e-6)

        val result = service(assemblyPolicy(thetaHigh = thetaHigh)).mergeOpenStories()

        assertEquals(1, result.mergedCount)
        assertEquals(older.id, store.stories.getValue(newer.id).mergedInto)
    }

    @Test
    @DisplayName("기사 쌍 평균 코사인이 θ_high 아래인 쌍은 합치지 않는다")
    fun skipPairBelowThetaHigh() = runBlocking {
        seedStory(base, openedAt = NOW.minus(Duration.ofHours(2)))
        seedStory(far, openedAt = NOW.minus(Duration.ofHours(1)))

        val result = service().mergeOpenStories()

        assertEquals(0, result.mergedCount)
        assertTrue(store.stories.values.all { it.status == StoryStatus.OPEN })
        assertTrue(store.outboxes.isEmpty())
    }

    @Test
    @DisplayName("centroid 코사인이 θ_high 이상이어도 기사 쌍 평균 코사인이 θ_high 아래인 기사 여럿의 story 쌍은 합치지 않는다")
    fun skipScatteredPairWithCloseCentroids() = runBlocking {
        val thetaHigh = assemblyPolicy().thetaHigh
        val older = seedStory(unitEmbedding(1f, 0f), unitEmbedding(0f, 1f), openedAt = NOW.minus(Duration.ofHours(2)))
        val newer = seedStory(unitEmbedding(1f, 0.5f), unitEmbedding(0.5f, 1f), openedAt = NOW.minus(Duration.ofHours(1)))
        assertTrue(older.centroid.cosine(newer.centroid) >= thetaHigh)
        assertTrue(older.centroid.meanPairCosine(newer.centroid) < thetaHigh)

        val result = service().mergeOpenStories()

        assertEquals(2, result.scannedCount)
        assertEquals(0, result.mergedCount)
        assertTrue(store.stories.values.all { it.status == StoryStatus.OPEN })
        assertTrue(store.mergeCalls.isEmpty())
        assertTrue(store.outboxes.isEmpty())
    }

    @Test
    @DisplayName("후보가 둘이면 centroid 코사인이 아니라 기사 쌍 평균 코사인이 높은 쪽부터 합친다")
    fun mergeHigherMeanPairCosineFirst() = runBlocking {
        val thetaHigh = assemblyPolicy().thetaHigh
        val tight = seedStory(unitEmbedding(3f, 2f), openedAt = NOW.minus(Duration.ofHours(3)))
        val scattered = seedStory(
            unitEmbedding(1f, 0f, 0.9f),
            unitEmbedding(1f, 0f, -0.9f),
            openedAt = NOW.minus(Duration.ofHours(2))
        )
        val subject = seedStory(base, openedAt = NOW.minus(Duration.ofHours(1)))
        assertTrue(subject.centroid.cosine(scattered.centroid) > subject.centroid.cosine(tight.centroid))
        assertTrue(subject.centroid.meanPairCosine(tight.centroid) > subject.centroid.meanPairCosine(scattered.centroid))
        assertTrue(subject.centroid.meanPairCosine(scattered.centroid) >= thetaHigh)
        assertTrue(tight.centroid.meanPairCosine(scattered.centroid) < thetaHigh)

        val result = service().mergeOpenStories()

        assertEquals(1, result.mergedCount)
        val (target, source) = store.mergeCalls.first()
        assertEquals(tight.id, target.id)
        assertEquals(subject.id, source.id)
        assertEquals(tight.id, store.stories.getValue(subject.id).mergedInto)
    }

    @Test
    @DisplayName("한 틱에서 하나를 흡수한 story는 흡수 뒤의 기사 쌍 평균 코사인이 θ_high 아래인 다음 후보를 합치지 않는다")
    fun recheckMeanPairCosineAfterAbsorb() = runBlocking {
        val thetaHigh = assemblyPolicy().thetaHigh
        val openedAt = NOW.minus(Duration.ofHours(1))
        val subject = seedStory(base, openedAt = openedAt, storyId = SMALLER_STORY_ID)
        val closer = seedStory(unitEmbedding(0.72f, 0.694f), openedAt = openedAt, storyId = LARGER_STORY_ID)
        val next = seedStory(unitEmbedding(0.71f, -0.704f), openedAt = openedAt, storyId = LARGEST_STORY_ID)
        assertTrue(subject.centroid.meanPairCosine(closer.centroid) > subject.centroid.meanPairCosine(next.centroid))
        assertTrue(subject.centroid.meanPairCosine(next.centroid) >= thetaHigh)
        assertTrue(subject.absorb(closer, NOW).centroid.meanPairCosine(next.centroid) < thetaHigh)

        val result = service().mergeOpenStories()

        assertEquals(1, result.mergedCount)
        assertEquals(subject.id, store.stories.getValue(closer.id).mergedInto)
        assertEquals(StoryStatus.OPEN, store.stories.getValue(next.id).status)
    }

    @Test
    @DisplayName("합산 기사 수가 상한을 넘는 쌍은 합치지 않는다")
    fun skipPairOverMaxArticles() = runBlocking {
        seedStory(base, base, openedAt = NOW.minus(Duration.ofHours(2)))
        seedStory(near, openedAt = NOW.minus(Duration.ofHours(1)))

        val result = service(assemblyPolicy(maxArticles = 2)).mergeOpenStories()

        assertEquals(0, result.mergedCount)
        assertTrue(store.stories.values.all { it.status == StoryStatus.OPEN })
    }

    @Test
    @DisplayName("CLOSED story는 후보에서 뺀다")
    fun skipClosedPartner() = runBlocking {
        seedStory(base, openedAt = NOW.minus(Duration.ofHours(2)))
        val closed = seedStory(near, openedAt = NOW.minus(Duration.ofHours(1)))
        store.stories[closed.id] = closed.close(NOW)

        val result = service().mergeOpenStories()

        assertEquals(0, result.mergedCount)
        assertNull(store.stories.getValue(closed.id).mergedInto)
    }

    @Test
    @DisplayName("합치는 사이 어느 한쪽이 바뀌면 그 쌍을 건너뛰고 다음 틱에 맡긴다")
    fun skipPairOnVersionConflict() = runBlocking {
        seedStory(base, openedAt = NOW.minus(Duration.ofHours(2)))
        seedStory(near, openedAt = NOW.minus(Duration.ofHours(1)))
        store.mergeOutcomes += ReorganizeOutcome.STORY_CHANGED

        val result = service().mergeOpenStories()

        assertEquals(0, result.mergedCount)
        assertEquals(1, result.conflictedCount)
        assertTrue(store.stories.values.all { it.status == StoryStatus.OPEN })
        assertTrue(store.outboxes.isEmpty())
    }

    @Test
    @DisplayName("한 틱에서 흡수된 story는 다시 스캔하지 않고 생존자는 이어서 합쳐진다")
    fun chainMergesWithinOneTick() = runBlocking {
        val oldest = seedStory(base, openedAt = NOW.minus(Duration.ofHours(3)))
        val middle = seedStory(near, openedAt = NOW.minus(Duration.ofHours(2)))
        val newest = seedStory(base, openedAt = NOW.minus(Duration.ofHours(1)))

        val result = service().mergeOpenStories()

        assertEquals(3, result.scannedCount)
        assertEquals(2, result.mergedCount)
        val survivor = store.stories.getValue(oldest.id)
        assertEquals(StoryStatus.OPEN, survivor.status)
        assertEquals(3, survivor.articleCount)
        assertEquals(StoryStatus.CLOSED, store.stories.getValue(middle.id).status)
        assertEquals(StoryStatus.CLOSED, store.stories.getValue(newest.id).status)
        assertTrue(index.points.values.all { it.storyId == oldest.id })
        assertEquals(2, store.outboxes.size)
    }

    @Test
    @DisplayName("서로를 noMergeWith에 가진 쌍은 기사 쌍 평균 코사인이 θ_high 이상이어도 합치지 않는다")
    fun skipPairBlockedOnBothSides() = runBlocking {
        val older = seedStory(base, openedAt = NOW.minus(Duration.ofHours(2)))
        val newer = seedStory(near, openedAt = NOW.minus(Duration.ofHours(1)))
        store.stories[older.id] = blocked(older, setOf(newer.id))
        store.stories[newer.id] = blocked(newer, setOf(older.id))

        val result = service().mergeOpenStories()

        assertEquals(2, result.scannedCount)
        assertEquals(0, result.mergedCount)
        assertEquals(0, result.conflictedCount)
        assertTrue(store.stories.values.all { it.status == StoryStatus.OPEN })
        assertTrue(store.mergeCalls.isEmpty())
        assertTrue(store.outboxes.isEmpty())
    }

    @Test
    @DisplayName("한쪽만 상대를 noMergeWith에 가진 쌍도 합치지 않는다")
    fun skipPairBlockedOnOneSide() = runBlocking {
        val older = seedStory(base, openedAt = NOW.minus(Duration.ofHours(2)))
        val newer = seedStory(near, openedAt = NOW.minus(Duration.ofHours(1)))
        store.stories[newer.id] = blocked(newer, setOf(older.id))

        val result = service().mergeOpenStories()

        assertEquals(0, result.mergedCount)
        assertTrue(store.stories.values.all { it.status == StoryStatus.OPEN })
        assertTrue(store.mergeCalls.isEmpty())
    }

    @Test
    @DisplayName("앞선 병합으로 금지 쌍을 물려받은 생존자는 그 상대와 같은 틱에 합치지 않는다")
    fun skipPartnerBlockedByInheritedPair() = runBlocking {
        val openedAt = NOW.minus(Duration.ofHours(1))
        val subject = seedStory(base, openedAt = openedAt, storyId = SMALLER_STORY_ID)
        val first = seedStory(base, openedAt = openedAt, storyId = LARGER_STORY_ID)
        val second = seedStory(near, openedAt = openedAt, storyId = LARGEST_STORY_ID)
        store.stories[first.id] = blocked(first, setOf(second.id))

        val result = service().mergeOpenStories()

        assertEquals(1, result.mergedCount)
        val survivor = store.stories.getValue(subject.id)
        assertEquals(2, survivor.articleCount)
        assertEquals(setOf(second.id), survivor.noMergeWith)
        assertEquals(subject.id, store.stories.getValue(first.id).mergedInto)
        assertEquals(StoryStatus.OPEN, store.stories.getValue(second.id).status)
        assertEquals(1, store.mergeCalls.size)
    }

    @Test
    @DisplayName("금지 쌍의 양쪽이 각각 다른 story에 흡수되면 흡수한 두 story를 합치지 않는다")
    fun skipPairWhoseBlockedCounterpartsWereAbsorbedCrosswise() = runBlocking {
        val c = seedStory(base, openedAt = NOW.minus(Duration.ofHours(2)))
        val d = seedStory(near, openedAt = NOW.minus(Duration.ofHours(1)))
        val a = seedAbsorbed(into = d, noMergeWith = setOf(B_STORY_ID), storyId = A_STORY_ID)
        val b = seedAbsorbed(into = c, noMergeWith = setOf(A_STORY_ID), storyId = B_STORY_ID)
        store.stories[c.id] = blocked(c, setOf(a.id))
        store.stories[d.id] = blocked(d, setOf(b.id))

        val result = service().mergeOpenStories()

        assertEquals(2, result.scannedCount)
        assertEquals(0, result.mergedCount)
        assertEquals(StoryStatus.OPEN, store.stories.getValue(c.id).status)
        assertEquals(StoryStatus.OPEN, store.stories.getValue(d.id).status)
        assertTrue(store.mergeCalls.isEmpty())
        assertTrue(store.outboxes.isEmpty())
    }

    @Test
    @DisplayName("금지 상대가 두 단계에 걸쳐 흡수됐어도 끝까지 따라간 story와 합치지 않는다")
    fun skipPairBlockedThroughTwoStepMergeChain() = runBlocking {
        val a = seedStory(base, openedAt = NOW.minus(Duration.ofHours(2)))
        val e = seedStory(near, openedAt = NOW.minus(Duration.ofHours(1)))
        val c = seedAbsorbed(into = e)
        val b = seedAbsorbed(into = c)
        store.stories[a.id] = blocked(a, setOf(b.id))

        val result = service().mergeOpenStories()

        assertEquals(0, result.mergedCount)
        assertTrue(store.stories.values.filter { it.id == a.id || it.id == e.id }.all { it.status == StoryStatus.OPEN })
        assertTrue(store.mergeCalls.isEmpty())
    }

    @Test
    @DisplayName("mergedInto 사슬이 돌아도 끝나고 그 금지 상대는 병합을 막지 않는다")
    fun finishOnCyclicMergeChain() = runBlocking {
        val a = seedStory(base, openedAt = NOW.minus(Duration.ofHours(2)))
        val x = seedStory(near, openedAt = NOW.minus(Duration.ofHours(1)))
        store.stories[A_STORY_ID] = absorbedStory(id = A_STORY_ID, mergedInto = B_STORY_ID)
        store.stories[B_STORY_ID] = absorbedStory(id = B_STORY_ID, mergedInto = A_STORY_ID)
        store.stories[a.id] = blocked(a, setOf(A_STORY_ID))

        val result = service().mergeOpenStories()

        assertEquals(1, result.mergedCount)
        assertEquals(a.id, store.stories.getValue(x.id).mergedInto)
    }

    @Test
    @DisplayName("금지 상대가 자기 자신에 흡수된 story는 다른 story와 합쳐진다")
    fun mergeWhenBlockedCounterpartWasAbsorbedIntoSelf() = runBlocking {
        val a = seedStory(base, openedAt = NOW.minus(Duration.ofHours(2)))
        val x = seedStory(near, openedAt = NOW.minus(Duration.ofHours(1)))
        val b = seedAbsorbed(into = a)
        store.stories[a.id] = blocked(a, setOf(b.id))

        val result = service().mergeOpenStories()

        assertEquals(1, result.mergedCount)
        assertEquals(a.id, store.stories.getValue(x.id).mergedInto)
        assertEquals(2, store.stories.getValue(a.id).articleCount)
    }

    @Test
    @DisplayName("noMergeWith가 빈 story끼리는 금지 상대를 조회하지 않는다")
    fun skipCounterpartLookupWithoutNoMergeWith() = runBlocking {
        val older = seedStory(base, openedAt = NOW.minus(Duration.ofHours(2)))
        val newer = seedStory(near, openedAt = NOW.minus(Duration.ofHours(1)))

        service().mergeOpenStories()

        assertEquals(listOf(setOf(older.id)), store.findByIdsCalls)
        assertEquals(older.id, store.stories.getValue(newer.id).mergedInto)
    }

    @Test
    @DisplayName("금지 상대는 사슬 한 단계에 한 번씩 묶어 조회하고 같은 틱에서 다시 조회하지 않는다")
    fun lookUpCounterpartsOncePerChainStep() = runBlocking {
        val a = seedStory(base, openedAt = NOW.minus(Duration.ofHours(2)))
        val e = seedStory(near, openedAt = NOW.minus(Duration.ofHours(1)))
        val c = seedAbsorbed(into = e)
        val b = seedAbsorbed(into = c)
        store.stories[a.id] = blocked(a, setOf(b.id))

        service().mergeOpenStories()

        assertEquals(listOf(setOf(a.id), setOf(b.id), setOf(c.id), setOf(e.id)), store.findByIdsCalls)
    }

    @Test
    @DisplayName("주기 병합의 생존자는 autoSplitDisabled를 새로 얻지 않는다")
    fun periodicMergeKeepsAutoSplitEnabled() = runBlocking {
        val older = seedStory(base, openedAt = NOW.minus(Duration.ofHours(2)))
        seedStory(near, openedAt = NOW.minus(Duration.ofHours(1)))

        service().mergeOpenStories()

        assertFalse(store.stories.getValue(older.id).autoSplitDisabled)
    }

    @Test
    @DisplayName("scan-window 밖에서 연 story는 스캔하지 않는다")
    fun skipStoriesOutsideScanWindow() = runBlocking {
        seedStory(base, openedAt = NOW.minus(Duration.ofHours(25)))
        seedStory(near, openedAt = NOW.minus(Duration.ofHours(26)))

        val result = service().mergeOpenStories()

        assertEquals(0, result.scannedCount)
        assertEquals(0, result.mergedCount)
    }

    @Test
    @DisplayName("색인 이전이 실패해도 병합은 유지되고 실패 수를 센다")
    fun keepMergeWhenIndexReassignFails() = runBlocking {
        val older = seedStory(base, openedAt = NOW.minus(Duration.ofHours(2)))
        val newer = seedStory(near, openedAt = NOW.minus(Duration.ofHours(1)))
        val service = MergeStoriesService(
            storyPersistencePort = store,
            candidateIndexPort = FailingReassignIndexPort(index),
            reorganizePersistencePort = store,
            eventSerializer = serializer,
            mergePolicy = mergePolicy(),
            assemblyPolicy = assemblyPolicy(),
            clock = StoryTestFixture.CLOCK
        )

        val result = service.mergeOpenStories()

        assertEquals(1, result.mergedCount)
        assertEquals(1, result.indexReassignFailureCount)
        assertEquals(older.id, store.stories.getValue(newer.id).mergedInto)
    }

    @Test
    @DisplayName("운영자 병합은 θ 검사 없이 지정한 쪽이 살아남는다")
    fun mergePairIgnoresThetaAndSurvivorRule() = runBlocking {
        val older = seedStory(base, openedAt = NOW.minus(Duration.ofHours(2)))
        val newer = seedStory(far, openedAt = NOW.minus(Duration.ofHours(1)))

        val result = service().mergeStoryPair(MergeStoryPairCommand(targetStoryId = newer.id, sourceStoryId = older.id))

        assertEquals(newer.id, result.survivor.id)
        assertEquals(older.id, result.mergedStoryId)
        assertEquals(2, result.survivor.articleCount)
        assertEquals(newer.id, store.stories.getValue(older.id).mergedInto)
        assertEquals(StoryOutboxEventType.MERGED, store.outboxes.single().eventType)
        assertTrue(index.points.values.all { it.storyId == newer.id })
    }

    @Test
    @DisplayName("운영자 병합은 금지 쌍을 합치고 그 쌍을 지우며 autoSplitDisabled를 남긴다")
    fun mergePairIgnoresNoMergeWithAndDisablesAutoSplit() = runBlocking {
        val target = seedStory(base, openedAt = NOW.minus(Duration.ofHours(2)))
        val source = seedStory(far, openedAt = NOW.minus(Duration.ofHours(1)))
        val other = StoryId.newId()
        store.stories[target.id] = blocked(target, setOf(source.id))
        store.stories[source.id] = blocked(source, setOf(target.id, other))

        val result = service().mergeStoryPair(MergeStoryPairCommand(targetStoryId = target.id, sourceStoryId = source.id))

        val survivor = store.stories.getValue(target.id)
        assertEquals(2, survivor.articleCount)
        assertEquals(setOf(other), survivor.noMergeWith)
        assertTrue(survivor.autoSplitDisabled)
        assertTrue(result.survivor.autoSplitDisabled)
        assertEquals(target.id, store.stories.getValue(source.id).mergedInto)
        assertEquals(StoryOutboxEventType.MERGED, store.outboxes.single().eventType)
    }

    @Test
    @DisplayName("운영자 병합은 없는 story와 닫힌 story를 거부한다")
    fun rejectPairOfMissingOrClosedStory() = runBlocking {
        val open = seedStory(base, openedAt = NOW.minus(Duration.ofHours(2)))
        val closed = seedStory(near, openedAt = NOW.minus(Duration.ofHours(1)))
        store.stories[closed.id] = closed.close(NOW)

        val notFound = assertFailsWith<StoryOperationException> {
            service().mergeStoryPair(MergeStoryPairCommand(targetStoryId = open.id, sourceStoryId = StoryId.newId()))
        }
        assertEquals(StoryOperationErrorCode.STORY_NOT_FOUND, notFound.errorCode)

        val notOpen = assertFailsWith<StoryOperationException> {
            service().mergeStoryPair(MergeStoryPairCommand(targetStoryId = open.id, sourceStoryId = closed.id))
        }
        assertEquals(StoryOperationErrorCode.STORY_NOT_OPEN, notOpen.errorCode)
    }

    @Test
    @DisplayName("운영자 병합은 같은 story와 상한 초과 쌍을 거부한다")
    fun rejectIncompatiblePair() = runBlocking {
        val target = seedStory(base, base, openedAt = NOW.minus(Duration.ofHours(2)))
        val source = seedStory(near, openedAt = NOW.minus(Duration.ofHours(1)))

        val self = assertFailsWith<StoryOperationException> {
            service().mergeStoryPair(MergeStoryPairCommand(targetStoryId = target.id, sourceStoryId = target.id))
        }
        assertEquals(StoryOperationErrorCode.MERGE_INCOMPATIBLE, self.errorCode)

        val overMax = assertFailsWith<StoryOperationException> {
            service(assemblyPolicy(maxArticles = 2))
                .mergeStoryPair(MergeStoryPairCommand(targetStoryId = target.id, sourceStoryId = source.id))
        }
        assertEquals(StoryOperationErrorCode.MERGE_INCOMPATIBLE, overMax.errorCode)
        assertTrue(store.outboxes.isEmpty())
    }

    @Test
    @DisplayName("운영자 병합 중 story가 바뀌면 실패로 알린다")
    fun reportConflictOnPairVersionChange() = runBlocking {
        val target = seedStory(base, openedAt = NOW.minus(Duration.ofHours(2)))
        val source = seedStory(near, openedAt = NOW.minus(Duration.ofHours(1)))
        store.mergeOutcomes += ReorganizeOutcome.STORY_CHANGED

        val conflict = assertFailsWith<StoryOperationException> {
            service().mergeStoryPair(MergeStoryPairCommand(targetStoryId = target.id, sourceStoryId = source.id))
        }

        assertEquals(StoryOperationErrorCode.REORGANIZE_CONFLICT, conflict.errorCode)
        assertTrue(store.stories.values.all { it.status == StoryStatus.OPEN })
        assertTrue(store.outboxes.isEmpty())
    }

    private fun service(policy: AssemblyPolicy = assemblyPolicy()): MergeStoriesService {
        return MergeStoriesService(
            storyPersistencePort = store,
            candidateIndexPort = index,
            reorganizePersistencePort = store,
            eventSerializer = serializer,
            mergePolicy = mergePolicy(),
            assemblyPolicy = policy,
            clock = StoryTestFixture.CLOCK
        )
    }

    private fun mergePolicy(): StoryMergePolicy {
        return StoryMergePolicy(scanWindow = Duration.ofHours(24), scanLimit = 200)
    }

    /**
     * 주어진 벡터의 기사들로 story 하나를 저장소와 색인에 심는다.
     */
    private suspend fun seedStory(
        vararg embeddings: Embedding,
        openedAt: Instant,
        storyId: StoryId = StoryId.newId()
    ): Story {
        val articles = embeddings.mapIndexed { i, embedding ->
            article(
                newsId = NewsId.of(UUID.randomUUID()),
                title = "후보 기사 ${storyId.value.toString().takeLast(4)}-$i",
                embedding = embedding,
                storyId = storyId,
                collectedAt = openedAt
            )
        }
        val story = articles.drop(1).fold(Story.open(articles.first(), openedAt)) { acc, article -> acc.attach(article, openedAt) }
        store.seed(story, *articles.toTypedArray())
        index.upsert(articles.map { IndexedArticle.from(it) })

        return story
    }

    /**
     * [story]와 같은 상태에 병합 금지 상대만 [noMergeWith]로 바꾼 story.
     */
    private fun blocked(story: Story, noMergeWith: Set<StoryId>): Story {
        return StoryTestFixture.restoredStory(
            id = story.id,
            status = story.status,
            centroid = story.centroid,
            articleCount = story.articleCount,
            keywords = story.keywords,
            openedAt = story.openedAt,
            lastArticleAt = story.lastArticleAt,
            closedAt = story.closedAt,
            parentStoryId = story.parentStoryId,
            mergedInto = story.mergedInto,
            noMergeWith = noMergeWith,
            autoSplitDisabled = story.autoSplitDisabled,
            version = story.version
        )
    }

    /**
     * [into]에 흡수돼 닫힌 story를 저장소에만 심는다.
     */
    private fun seedAbsorbed(into: Story, noMergeWith: Set<StoryId> = emptySet(), storyId: StoryId = StoryId.newId()): Story {
        val absorbed = absorbedStory(id = storyId, mergedInto = into.id, noMergeWith = noMergeWith)
        store.stories[absorbed.id] = absorbed

        return absorbed
    }

    /**
     * [mergedInto]에 흡수돼 닫힌 story.
     */
    private fun absorbedStory(id: StoryId, mergedInto: StoryId, noMergeWith: Set<StoryId> = emptySet()): Story {
        return StoryTestFixture.restoredStory(
            id = id,
            status = StoryStatus.CLOSED,
            openedAt = NOW.minus(Duration.ofHours(3)),
            closedAt = NOW.minus(Duration.ofMinutes(30)),
            mergedInto = mergedInto,
            noMergeWith = noMergeWith
        )
    }

    /** story 단위 이전이 항상 실패하는 색인. */
    private class FailingReassignIndexPort(
        private val delegate: InMemoryCandidateIndexPort
    ) : CandidateIndexPort by delegate {

        override suspend fun reassignStory(from: StoryId, to: StoryId) {
            throw IllegalStateException("index unavailable")
        }
    }

    private companion object {
        val SMALLER_STORY_ID: StoryId = StoryId.of(UUID.fromString("018f0000-0000-7000-8000-0000000000c1"))
        val LARGER_STORY_ID: StoryId = StoryId.of(UUID.fromString("018f0000-0000-7000-8000-0000000000c2"))
        val LARGEST_STORY_ID: StoryId = StoryId.of(UUID.fromString("018f0000-0000-7000-8000-0000000000c3"))
        val A_STORY_ID: StoryId = StoryId.of(UUID.fromString("018f0000-0000-7000-8000-0000000000a1"))
        val B_STORY_ID: StoryId = StoryId.of(UUID.fromString("018f0000-0000-7000-8000-0000000000b1"))
    }
}
