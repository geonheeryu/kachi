package me.rgunny.kachi.story.adapter.outbound.persistence.outbox

import java.time.Duration
import java.time.Instant
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.runBlocking
import me.rgunny.kachi.story.adapter.outbound.persistence.PersistenceAdapterIntegrationTest
import me.rgunny.kachi.story.domain.outbox.StoryOutbox
import me.rgunny.kachi.story.domain.outbox.StoryOutboxClaim
import me.rgunny.kachi.story.domain.outbox.StoryOutboxEventType
import me.rgunny.kachi.story.domain.outbox.StoryOutboxId
import me.rgunny.kachi.story.domain.outbox.StoryOutboxStatus
import me.rgunny.kachi.story.fixture.StoryTestFixture
import me.rgunny.kachi.story.support.MongoIndexes
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Nested
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.EnumSource
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.dao.DuplicateKeyException
import org.springframework.data.mongodb.core.ReactiveMongoTemplate

@DisplayName("StoryOutboxPersistenceAdapter 통합 테스트")
class StoryOutboxPersistenceAdapterIntegrationTest : PersistenceAdapterIntegrationTest() {

    @Autowired
    private lateinit var adapter: StoryOutboxPersistenceAdapter

    @Autowired
    private lateinit var mongoTemplate: ReactiveMongoTemplate

    private val now = StoryTestFixture.NOW

    @BeforeEach
    fun cleanUp() {
        mongoTemplate.remove(StoryOutboxMongoDocument::class.java).all().block()
    }

    @Nested
    @DisplayName("save() / findById()")
    inner class SaveAndFindById {

        @Test
        @DisplayName("outbox 도메인을 저장하고 전 필드를 그대로 복원한다")
        fun saveAndRestoreAllFields() = runBlocking {
            val outbox = StoryTestFixture.outbox(now = now)

            adapter.save(outbox)
            val found = adapter.findById(outbox.id)

            assertNotNull(found)
            assertEquals(outbox.id, found.id)
            assertEquals(StoryOutboxEventType.ARTICLE_ATTACHED, found.eventType)
            assertEquals(StoryTestFixture.OUTBOX_EVENT_KEY, found.eventKey)
            assertEquals(StoryTestFixture.OUTBOX_PARTITION_KEY, found.partitionKey)
            assertEquals(StoryTestFixture.OUTBOX_PAYLOAD, found.payload)
            assertEquals(StoryOutboxStatus.PENDING, found.status)
            assertEquals(0, found.retryCount)
            assertEquals(now, found.nextRetryAt)
            assertNull(found.lastError)
            assertNull(found.publishedAt)
            assertNull(found.claim)
            assertEquals(now, found.createdAt)
            assertEquals(now, found.updatedAt)
        }

        @Test
        @DisplayName("PUBLISHING 행의 소유자와 점유 시각은 두 필드로 저장되고 하나의 claim으로 복원된다")
        fun restoreClaimFromTwoFields() = runBlocking {
            val publishing = StoryTestFixture.outbox(now = now).markPublishing(now = now, claimedBy = PUBLISHER)

            adapter.save(publishing)
            val found = adapter.findById(publishing.id)

            assertNotNull(found)
            assertEquals(StoryOutboxStatus.PUBLISHING, found.status)
            assertEquals(StoryOutboxClaim(claimedBy = PUBLISHER, claimedAt = now), found.claim)
        }

        @Test
        @DisplayName("없는 id를 조회하면 null이다")
        fun findByIdReturnsNullWhenAbsent() = runBlocking {
            assertNull(adapter.findById(StoryOutboxId.newId()))
        }

        @Test
        @DisplayName("같은 eventKey는 두 번 저장할 수 없다")
        fun rejectDuplicateEventKey() = runBlocking {
            adapter.save(StoryTestFixture.outbox(eventKey = "duplicated-key", now = now))

            assertFailsWith<DuplicateKeyException> {
                adapter.save(StoryTestFixture.outbox(eventKey = "duplicated-key", now = now))
            }
            Unit
        }
    }

    @Nested
    @DisplayName("findPublishable()")
    inner class FindPublishable {

        @Test
        @DisplayName("차례가 된 PENDING 행만 nextRetryAt, createdAt 순으로 읽는다")
        fun findPendingInOrder() = runBlocking {
            val later = save(eventKey = "later", nextRetryAt = now, createdAt = now.plusSeconds(10))
            val earlier = save(eventKey = "earlier", nextRetryAt = now, createdAt = now)
            val first = save(eventKey = "first", nextRetryAt = now.minusSeconds(30), createdAt = now.plusSeconds(20))

            val publishable = adapter.findPublishable(StoryOutboxEventType.ARTICLE_ATTACHED, now, batchSize = 10)

            assertEquals(listOf(first.id, earlier.id, later.id), publishable.map { it.id })
        }

        @Test
        @DisplayName("batchSize를 넘겨 읽지 않는다")
        fun limitByBatchSize() = runBlocking {
            save(eventKey = "a", nextRetryAt = now)
            save(eventKey = "b", nextRetryAt = now)

            assertEquals(1, adapter.findPublishable(StoryOutboxEventType.ARTICLE_ATTACHED, now, batchSize = 1).size)
        }

        @Test
        @DisplayName("차례가 아닌 행과 PENDING이 아닌 행은 제외한다")
        fun excludeNotPublishable() = runBlocking {
            save(eventKey = "future", nextRetryAt = now.plusSeconds(1))
            save(eventKey = "publishing", status = StoryOutboxStatus.PUBLISHING, claim = claim())
            save(eventKey = "published", status = StoryOutboxStatus.PUBLISHED, publishedAt = now)
            save(eventKey = "dead", status = StoryOutboxStatus.DEAD, lastError = "broker down")

            assertTrue(adapter.findPublishable(StoryOutboxEventType.ARTICLE_ATTACHED, now, batchSize = 10).isEmpty())
        }

        @Test
        @DisplayName("요청한 종류의 행만 읽는다")
        fun findOnlyRequestedType() = runBlocking {
            save(eventKey = "other", eventType = StoryOutboxEventType.MERGED, nextRetryAt = now.minusSeconds(30))
            val requested = save(eventKey = "requested")

            val publishable = adapter.findPublishable(StoryOutboxEventType.ARTICLE_ATTACHED, now, batchSize = 1)

            assertEquals(listOf(requested.id), publishable.map { it.id })
        }

        @Test
        @DisplayName("index로 찾고 읽은 뒤 정렬하지 않는다")
        fun useIndex() = runBlocking {
            val indexes = MongoIndexes(mongoTemplate)
            val query = publishableQuery(StoryOutboxEventType.ARTICLE_ATTACHED, now, batchSize = 10)

            assertEquals(
                setOf("ix_story_outboxes_status_event_type_next_retry_at_created_at"),
                indexes.chosenFor(StoryOutboxMongoDocument::class, query).toSet()
            )
            assertFalse("SORT" in indexes.stagesFor(StoryOutboxMongoDocument::class, query))
        }
    }

    @Nested
    @DisplayName("claimPublishing()")
    inner class ClaimPublishing {

        @Test
        @DisplayName("PENDING 행을 PUBLISHING으로 옮기고 소유권을 돌려준다")
        fun claimPendingOutbox() = runBlocking {
            val pending = save(eventKey = "claimable", nextRetryAt = now)

            val claimed = adapter.claimPublishing(id = pending.id, claimedBy = PUBLISHER, now = now)

            assertNotNull(claimed)
            assertEquals(StoryOutboxStatus.PUBLISHING, claimed.status)
            assertEquals(StoryOutboxClaim(claimedBy = PUBLISHER, claimedAt = now), claimed.claim)
            assertEquals(claimed.claim, adapter.findById(pending.id)?.claim)
        }

        @Test
        @DisplayName("이미 잡혔거나 차례가 아니거나 없는 행은 잡지 못한다")
        fun rejectUnclaimable() = runBlocking {
            val publishing = save(eventKey = "publishing", status = StoryOutboxStatus.PUBLISHING, claim = claim())
            val future = save(eventKey = "future", nextRetryAt = now.plusSeconds(1))

            assertNull(adapter.claimPublishing(id = publishing.id, claimedBy = "other", now = now))
            assertNull(adapter.claimPublishing(id = future.id, claimedBy = PUBLISHER, now = now))
            assertNull(adapter.claimPublishing(id = StoryOutboxId.newId(), claimedBy = PUBLISHER, now = now))
        }

        @Test
        @DisplayName("같은 행을 동시에 잡으면 한쪽만 성공한다")
        fun onlyOneClaimSucceeds() = runBlocking {
            val pending = save(eventKey = "contested", nextRetryAt = now)

            val results = coroutineScope {
                listOf("publisher-1", "publisher-2").map { publisher ->
                    async(Dispatchers.IO) {
                        adapter.claimPublishing(id = pending.id, claimedBy = publisher, now = now)
                    }
                }.awaitAll()
            }

            assertEquals(1, results.count { it != null })
        }
    }

    @Nested
    @DisplayName("findStalePublishing()")
    inner class FindStalePublishing {

        @Test
        @DisplayName("기준 시각보다 오래 점유된 PUBLISHING 행만 오래된 순으로 읽는다")
        fun findStaleInOrder() = runBlocking {
            val oldest = save(
                eventKey = "oldest",
                status = StoryOutboxStatus.PUBLISHING,
                claim = claim(claimedAt = now.minus(Duration.ofMinutes(5)))
            )
            val stale = save(
                eventKey = "stale",
                status = StoryOutboxStatus.PUBLISHING,
                claim = claim(claimedAt = now.minus(Duration.ofMinutes(2)))
            )
            save(eventKey = "fresh", status = StoryOutboxStatus.PUBLISHING, claim = claim(claimedAt = now))
            save(eventKey = "pending", nextRetryAt = now)

            val recovered = adapter.findStalePublishing(threshold = now.minusSeconds(60), batchSize = 10)

            assertEquals(listOf(oldest.id, stale.id), recovered.map { it.id })
        }

        @Test
        @DisplayName("batchSize를 넘겨 읽지 않는다")
        fun limitByBatchSize() = runBlocking {
            save(eventKey = "a", status = StoryOutboxStatus.PUBLISHING, claim = claim(claimedAt = now.minusSeconds(300)))
            save(eventKey = "b", status = StoryOutboxStatus.PUBLISHING, claim = claim(claimedAt = now.minusSeconds(200)))

            assertEquals(1, adapter.findStalePublishing(threshold = now.minusSeconds(60), batchSize = 1).size)
        }
    }

    @Nested
    @DisplayName("finalize()")
    inner class Finalize {

        @Test
        @DisplayName("소유권이 그대로면 발행 결과를 확정하고 소유권을 비운다")
        fun finalizeWithMatchingClaim() = runBlocking {
            val claimed = save(eventKey = "finalizable", status = StoryOutboxStatus.PUBLISHING, claim = claim())
            val published = claimed.markPublished(now.plusSeconds(1))

            val finalized = adapter.finalize(published, expectedClaim = claim())

            assertTrue(finalized)
            val found = adapter.findById(claimed.id)
            assertNotNull(found)
            assertEquals(StoryOutboxStatus.PUBLISHED, found.status)
            assertEquals(now.plusSeconds(1), found.publishedAt)
            assertEquals(now.plusSeconds(1), found.updatedAt)
            assertNull(found.claim)
        }

        @Test
        @DisplayName("소유권이나 상태가 어긋나면 확정하지 않고 문서를 그대로 둔다")
        fun rejectFinalizeWithStaleClaim() = runBlocking {
            val claimed = save(eventKey = "contested", status = StoryOutboxStatus.PUBLISHING, claim = claim())
            val published = claimed.markPublished(now.plusSeconds(1))
            val pending = save(eventKey = "pending", nextRetryAt = now)

            assertFalse(adapter.finalize(published, expectedClaim = claim(claimedBy = "other")))
            assertFalse(adapter.finalize(published, expectedClaim = claim(claimedAt = now.plusSeconds(30))))
            assertFalse(adapter.finalize(publishedCopyOf(pending), expectedClaim = claim()))

            val found = adapter.findById(claimed.id)
            assertNotNull(found)
            assertEquals(StoryOutboxStatus.PUBLISHING, found.status)
            assertEquals(claim(), found.claim)
        }
    }

    @Nested
    @DisplayName("findByStatus()")
    inner class FindByStatus {

        @ParameterizedTest
        @EnumSource(StoryOutboxStatus::class)
        @DisplayName("요청한 상태의 행만 읽는다")
        fun findOnlyRequestedStatus(status: StoryOutboxStatus) = runBlocking {
            val stored = StoryOutboxStatus.entries.associateWith { saveWith(it) }

            assertEquals(
                listOf(stored.getValue(status).id),
                adapter.findByStatus(status, batchSize = 10).map { it.id }
            )
        }

        @Test
        @DisplayName("batchSize만큼만 오래된 순으로 읽는다")
        fun limitByBatchSize() = runBlocking {
            val older = save(
                eventKey = "dead-older",
                status = StoryOutboxStatus.DEAD,
                nextRetryAt = now.minus(Duration.ofMinutes(1)),
                lastError = "broker down"
            )
            save(eventKey = "dead-newer", status = StoryOutboxStatus.DEAD, lastError = "broker down")

            assertEquals(listOf(older.id), adapter.findByStatus(StoryOutboxStatus.DEAD, batchSize = 1).map { it.id })
            assertEquals(2, adapter.findByStatus(StoryOutboxStatus.DEAD, batchSize = 10).size)
        }
    }

    @Nested
    @DisplayName("findOldestCreatedAt()")
    inner class FindOldestCreatedAt {

        @Test
        @DisplayName("다시 시도할 때와 claim 여부에 상관없이 가장 먼저 만든 행의 생성 시각을 찾는다")
        fun findOldestAmongStatuses() = runBlocking {
            save(eventKey = "waiting", nextRetryAt = now.plusSeconds(60), createdAt = now.minusSeconds(100))
            save(
                eventKey = "stuck",
                status = StoryOutboxStatus.PUBLISHING,
                createdAt = now.minusSeconds(300),
                claim = claim()
            )

            assertEquals(now.minusSeconds(300), adapter.findOldestCreatedAt(UNPUBLISHED))
        }

        @Test
        @DisplayName("고른 상태의 행이 없으면 null이다")
        fun returnNullWithoutMatchingStatus() = runBlocking {
            saveWith(StoryOutboxStatus.PUBLISHED)
            saveWith(StoryOutboxStatus.DEAD)

            assertNull(adapter.findOldestCreatedAt(UNPUBLISHED))
        }

        @Test
        @DisplayName("상태와 생성 시각 index로 정렬 없이 찾는다")
        fun useStatusCreatedAtIndex() = runBlocking {
            StoryOutboxStatus.entries.forEach { saveWith(it) }
            val indexes = MongoIndexes(mongoTemplate)
            val query = oldestCreatedQuery(UNPUBLISHED)

            assertEquals(
                setOf("ix_story_outboxes_status_created_at"),
                indexes.chosenFor(StoryOutboxMongoDocument::class, query).toSet()
            )
            assertFalse("SORT" in indexes.stagesFor(StoryOutboxMongoDocument::class, query))
        }
    }

    @Nested
    @DisplayName("countByStatus()")
    inner class CountByStatus {

        @Test
        @DisplayName("요청한 상태의 행만 센다")
        fun countOnlyRequestedStatus() = runBlocking {
            StoryOutboxStatus.entries.forEach { saveWith(it) }
            save(eventKey = "dead-2", status = StoryOutboxStatus.DEAD, lastError = "broker down")

            assertEquals(2, adapter.countByStatus(StoryOutboxStatus.DEAD))
        }

        @Test
        @DisplayName("상태로 시작하는 index를 쓴다")
        fun useStatusIndex() = runBlocking {
            StoryOutboxStatus.entries.forEach { saveWith(it) }
            val indexes = MongoIndexes(mongoTemplate)

            val chosen = indexes.chosenFor(StoryOutboxMongoDocument::class, statusQuery(StoryOutboxStatus.DEAD))

            assertTrue(chosen.single().startsWith("ix_story_outboxes_status_"), "고른 index: $chosen")
        }
    }

    @Nested
    @DisplayName("recoverDead()")
    inner class RecoverDead {

        @Test
        @DisplayName("DEAD 행을 발행 대기 상태로 되돌린다")
        fun recoverOnlyDead() = runBlocking {
            val dead = save(eventKey = "dead", status = StoryOutboxStatus.DEAD, lastError = "broker down")

            assertTrue(adapter.recoverDead(dead.recoverToPending(now)))

            val found = assertNotNull(adapter.findById(dead.id))
            assertEquals(StoryOutboxStatus.PENDING, found.status)
            assertEquals(0, found.retryCount)
            assertEquals(now, found.nextRetryAt)
            assertNull(found.lastError)
            assertNull(found.claim)
        }

        @ParameterizedTest
        @EnumSource(value = StoryOutboxStatus::class, mode = EnumSource.Mode.EXCLUDE, names = ["DEAD"])
        @DisplayName("DEAD가 아닌 행은 바꾸지 않고 실패로 알린다")
        fun rejectNotDead(status: StoryOutboxStatus) = runBlocking {
            val stored = saveWith(status)
            val recovered = StoryTestFixture.restoredOutbox(
                id = stored.id,
                eventKey = stored.eventKey,
                status = StoryOutboxStatus.PENDING,
                nextRetryAt = now,
                createdAt = stored.createdAt,
                updatedAt = now
            )

            assertFalse(adapter.recoverDead(recovered))

            val found = assertNotNull(adapter.findById(stored.id))
            assertEquals(status, found.status)
            assertEquals(stored.updatedAt, found.updatedAt)
        }

        @Test
        @DisplayName("같은 행을 두 번 복구하면 두 번째는 실패한다")
        fun recoverOnlyOnce() = runBlocking {
            val dead = save(eventKey = "dead", status = StoryOutboxStatus.DEAD, lastError = "broker down")
            val recovered = dead.recoverToPending(now)

            assertTrue(adapter.recoverDead(recovered))
            assertFalse(adapter.recoverDead(recovered))
        }
    }

    @Nested
    @DisplayName("index")
    inner class Indexes {

        @Test
        @DisplayName("collection에 선언한 outbox index가 모두 만들어진다")
        fun createDeclaredIndexes() {
            val indexNames = mongoTemplate.indexOps(StoryOutboxMongoDocument::class.java)
                .indexInfo
                .collectList()
                .block()
                .orEmpty()
                .map { it.name }

            assertTrue(
                indexNames.containsAll(
                    listOf(
                        "ux_story_outboxes_event_key",
                        "ix_story_outboxes_status_next_retry_at",
                        "ix_story_outboxes_status_event_type_next_retry_at_created_at",
                        "ix_story_outboxes_status_claimed_at",
                        "ix_story_outboxes_status_created_at"
                    )
                ),
                "생성된 index: $indexNames"
            )
        }
    }

    /**
     * 정렬·조건 검증에 필요한 값 그대로 행을 만들어 저장한다.
     */
    private suspend fun save(
        eventKey: String,
        eventType: StoryOutboxEventType = StoryOutboxEventType.ARTICLE_ATTACHED,
        status: StoryOutboxStatus = StoryOutboxStatus.PENDING,
        nextRetryAt: Instant = now,
        createdAt: Instant = now,
        lastError: String? = null,
        publishedAt: Instant? = null,
        claim: StoryOutboxClaim? = null
    ): StoryOutbox {
        return adapter.save(
            StoryTestFixture.restoredOutbox(
                eventType = eventType,
                eventKey = eventKey,
                status = status,
                nextRetryAt = nextRetryAt,
                lastError = lastError,
                publishedAt = publishedAt,
                claim = claim,
                createdAt = createdAt
            )
        )
    }

    /**
     * 상태 하나에 맞는 행을 그 상태가 요구하는 필드까지 채워 저장한다.
     */
    private suspend fun saveWith(status: StoryOutboxStatus): StoryOutbox {
        return save(
            eventKey = "outbox-${status.name.lowercase()}",
            status = status,
            lastError = "broker down".takeIf { status == StoryOutboxStatus.DEAD },
            publishedAt = now.takeIf { status == StoryOutboxStatus.PUBLISHED },
            claim = claim().takeIf { status == StoryOutboxStatus.PUBLISHING }
        )
    }

    private fun claim(
        claimedBy: String = PUBLISHER,
        claimedAt: Instant = now
    ): StoryOutboxClaim {
        return StoryOutboxClaim(claimedBy = claimedBy, claimedAt = claimedAt)
    }

    /**
     * PENDING 행을 PUBLISHING을 거치지 않고 PUBLISHED로 바꾼 사본. 상태가 어긋난 finalize 요청을 만들 때 쓴다.
     */
    private fun publishedCopyOf(outbox: StoryOutbox): StoryOutbox {
        return StoryTestFixture.restoredOutbox(
            id = outbox.id,
            eventKey = outbox.eventKey,
            status = StoryOutboxStatus.PUBLISHED,
            publishedAt = now,
            createdAt = outbox.createdAt,
            updatedAt = now
        )
    }

    private companion object {
        const val PUBLISHER = "publisher-1"
        val UNPUBLISHED = setOf(StoryOutboxStatus.PENDING, StoryOutboxStatus.PUBLISHING)
    }
}
