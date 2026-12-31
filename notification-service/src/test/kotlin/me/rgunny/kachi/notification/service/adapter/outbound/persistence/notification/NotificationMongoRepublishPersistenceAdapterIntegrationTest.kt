package me.rgunny.kachi.notification.service.adapter.outbound.persistence.notification

import java.time.Duration
import java.time.Instant
import java.util.UUID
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
import me.rgunny.kachi.notification.application.port.outbound.notification.model.StalledNotificationCursor
import me.rgunny.kachi.notification.domain.Notification
import me.rgunny.kachi.notification.domain.NotificationChannel
import me.rgunny.kachi.notification.domain.NotificationHistory
import me.rgunny.kachi.notification.domain.NotificationId
import me.rgunny.kachi.notification.domain.NotificationOperation
import me.rgunny.kachi.notification.domain.NotificationOrigin
import me.rgunny.kachi.notification.domain.NotificationOutbox
import me.rgunny.kachi.notification.domain.NotificationOutboxStatus
import me.rgunny.kachi.notification.domain.NotificationStatus
import me.rgunny.kachi.notification.domain.retry.RetryPolicy
import me.rgunny.kachi.notification.service.adapter.outbound.persistence.PersistenceAdapterIntegrationTest
import me.rgunny.kachi.notification.service.adapter.outbound.persistence.operation.NotificationOperationDocument
import me.rgunny.kachi.notification.service.adapter.outbound.persistence.operation.NotificationOperationDocumentMapper
import me.rgunny.kachi.notification.service.adapter.outbound.persistence.outbox.NotificationMongoOutboxPersistenceAdapter
import me.rgunny.kachi.notification.service.adapter.outbound.persistence.outbox.NotificationOutboxDocument
import me.rgunny.kachi.notification.service.adapter.outbound.persistence.outbox.NotificationOutboxDocumentMapper
import me.rgunny.kachi.notification.service.fixture.NotificationServiceTestFixture.ADMIN_ID
import me.rgunny.kachi.notification.service.fixture.NotificationServiceTestFixture.NOW
import me.rgunny.kachi.notification.service.support.putOutbox
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.data.mongodb.core.ReactiveMongoTemplate
import org.springframework.data.mongodb.core.query.Criteria
import org.springframework.data.mongodb.core.query.Query
import org.springframework.transaction.reactive.TransactionalOperator

@DisplayName("NotificationMongoRepublishPersistenceAdapter 통합 테스트")
class NotificationMongoRepublishPersistenceAdapterIntegrationTest : PersistenceAdapterIntegrationTest() {

    @Autowired
    private lateinit var adapter: NotificationMongoRepublishPersistenceAdapter

    @Autowired
    private lateinit var notificationPersistenceAdapter: NotificationMongoPersistenceAdapter

    @Autowired
    private lateinit var outboxPersistenceAdapter: NotificationMongoOutboxPersistenceAdapter

    @Autowired
    private lateinit var mapper: NotificationDocumentMapper

    @Autowired
    private lateinit var outboxMapper: NotificationOutboxDocumentMapper

    @Autowired
    private lateinit var transactionalOperator: TransactionalOperator

    @Autowired
    private lateinit var mongoTemplate: ReactiveMongoTemplate

    @BeforeEach
    fun cleanUp() {
        mongoTemplate.remove(Query(), NotificationOutboxDocument::class.java).block()
        mongoTemplate.remove(Query(), NotificationHistoryDocument::class.java).block()
        mongoTemplate.remove(Query(), NotificationDocument::class.java).block()
        mongoTemplate.remove(Query(), NotificationOperationDocument::class.java).block()
    }

    @Test
    @DisplayName("REQUESTED와 RETRY_WAIT에 기준 시각보다 먼저 들어온 알림만 조회한다")
    fun findStalledStatuses() = runBlocking {
        val stalled = STALLED.map { saved(it, enteredAt = ENTERED_AT) }
        NotificationStatus.entries.filter { it !in STALLED }.forEach { saved(it, enteredAt = ENTERED_AT) }
        STALLED.forEach { saved(it, enteredAt = THRESHOLD) }

        val found = adapter.findStalled(enteredBefore = THRESHOLD, after = null, limit = 100)

        assertEquals(stalled.map { it.id }.toSet(), found.map { it.notification.id }.toSet())
        assertEquals(stalled.size, found.size)
    }

    @Test
    @DisplayName("들어온 시각이 같은 알림도 빠뜨리거나 되풀이하지 않고 이어서 조회한다")
    fun findStalledByPage() = runBlocking {
        val oldest = saved(enteredAt = ENTERED_AT.minusSeconds(1))
        val sameTime = (1..4).map { saved(enteredAt = ENTERED_AT) }.sortedBy { it.id.id.toString() }
        val newest = saved(enteredAt = ENTERED_AT.plusSeconds(1))

        val found = mutableListOf<NotificationId>()
        var cursor: StalledNotificationCursor? = null
        do {
            val page = adapter.findStalled(enteredBefore = THRESHOLD, after = cursor, limit = 2)
            found += page.map { it.notification.id }
            cursor = page.lastOrNull()?.let { StalledNotificationCursor.after(it.notification) }
        } while (page.isNotEmpty())

        assertEquals(listOf(oldest.id) + sameTime.map { it.id } + newest.id, found)
    }

    @Test
    @DisplayName("재발행 횟수는 REQUESTED로 돌아간 전이만 센다")
    fun countRepublishes() = runBlocking {
        val untouched = saved()
        val republished = saved()
        history(republished.id, NotificationStatus.REQUESTED, NotificationStatus.REQUESTED, 1)
        history(republished.id, NotificationStatus.REQUESTED, NotificationStatus.PROCESSING, 2)
        history(republished.id, NotificationStatus.RETRY_WAIT, NotificationStatus.REQUESTED, 3)

        val counts = adapter.findStalled(enteredBefore = THRESHOLD, after = null, limit = 10)
            .associate { it.notification.id to it.republishCount }

        assertEquals(mapOf(untouched.id to 0, republished.id to 2), counts)
    }

    @Test
    @DisplayName("끝나지 않은 outbox 가운데 발행을 기다리는 것을 DEAD보다 먼저 고르고 PUBLISHED는 고르지 않는다")
    fun findUnpublishedOutbox() = runBlocking {
        val both = saved()
        savedOutbox(both.id, NotificationOutboxStatus.DEAD)
        val pending = savedOutbox(both.id, NotificationOutboxStatus.PENDING)
        val publishedOnly = saved()
        savedOutbox(publishedOnly.id, NotificationOutboxStatus.PUBLISHED)

        val outboxes = adapter.findStalled(enteredBefore = THRESHOLD, after = null, limit = 10)
            .associate { it.notification.id to it.unpublishedOutbox?.id }

        assertEquals(mapOf(both.id to pending.id, publishedOnly.id to null), outboxes)
    }

    @Test
    @DisplayName("마지막으로 발행을 마친 시각을 함께 돌려주고 발행한 적이 없으면 null이다")
    fun findLastPublishedAt() = runBlocking {
        val published = saved()
        savedOutbox(published.id, NotificationOutboxStatus.PUBLISHED, publishedAt = NOW.minusSeconds(60))
        savedOutbox(published.id, NotificationOutboxStatus.PUBLISHED, publishedAt = NOW)
        val neverPublished = saved()
        savedOutbox(neverPublished.id, NotificationOutboxStatus.DEAD)

        val publishedAts = adapter.findStalled(enteredBefore = THRESHOLD, after = null, limit = 10)
            .associate { it.notification.id to it.lastPublishedAt }

        assertEquals(mapOf(published.id to NOW, neverPublished.id to null), publishedAts)
    }

    @Test
    @DisplayName("재발행한 알림, 이력, 새 outbox를 저장하고 relay가 그 outbox의 발행을 확정한다")
    fun saveRequestedWithNewOutbox() = runBlocking {
        val previous = saved(NotificationStatus.RETRY_WAIT)
        savedOutbox(previous.id, NotificationOutboxStatus.PUBLISHED)
        val outbox = newOutbox(previous.id)

        val stored = adapter.saveRequested(previous.republishToRequested(NOW, "republish"), previous, outbox)

        assertTrue(stored)
        val requested = found(previous.id)
        assertEquals(NotificationStatus.REQUESTED, requested.status)
        assertEquals(NOW, requested.lastTransitionAt)
        assertEquals(previous.dispatchAttempts, requested.dispatchAttempts)
        assertNull(requested.failureReason)
        assertEquals(1, historyCount(previous.id))
        assertTrue(publish(outbox))
        assertEquals(NotificationOutboxStatus.PUBLISHED, outboxPersistenceAdapter.findById(outbox.id)?.outboxStatus)
    }

    @Test
    @DisplayName("DEAD outbox를 되살릴 때는 새 outbox를 만들지 않는다")
    fun reviveDeadOutbox() = runBlocking {
        val previous = saved()
        val dead = savedOutbox(previous.id, NotificationOutboxStatus.DEAD)

        val stored = adapter.saveRequested(
            previous.republishToRequested(NOW, "republish"),
            previous,
            dead.recoverToPending(NOW),
        )

        assertTrue(stored)
        val revived = outboxes(previous.id).single()
        assertEquals(dead.id.id.toString(), revived.id)
        assertEquals(NotificationOutboxStatus.PENDING.name, revived.outboxStatus)
        assertEquals(0, revived.retryCount)
        assertEquals(NOW, revived.nextRetryAt)
        assertNull(revived.lastError)
        assertEquals(dead.eventPayload, revived.eventPayload)
    }

    @Test
    @DisplayName("발행을 기다리거나 발행 중인 outbox가 있으면 재발행도 종료도 저장하지 않는다")
    fun rejectWhenLiveOutboxExists() = runBlocking {
        listOf(NotificationOutboxStatus.PENDING, NotificationOutboxStatus.PUBLISHING).forEach { status ->
            val previous = saved()
            savedOutbox(previous.id, status)

            assertFalse(
                adapter.saveRequested(previous.republishToRequested(NOW, "republish"), previous, newOutbox(previous.id)),
            )
            assertFalse(adapter.saveExpired(previous.expireToDead(NOW, "expired"), previous))

            assertUnchanged(previous, outboxCount = 1)
        }
    }

    @Test
    @DisplayName("발행을 기다리는 outbox가 있으면 DEAD outbox를 되살리지 않는다")
    fun rejectRevivalBesideLiveOutbox() = runBlocking {
        val previous = saved()
        val dead = savedOutbox(previous.id, NotificationOutboxStatus.DEAD)
        savedOutbox(previous.id, NotificationOutboxStatus.PENDING)

        val stored = adapter.saveRequested(
            previous.republishToRequested(NOW, "republish"),
            previous,
            dead.recoverToPending(NOW),
        )

        assertFalse(stored)
        assertUnchanged(previous, outboxCount = 2)
        assertEquals(NotificationOutboxStatus.DEAD, outboxPersistenceAdapter.findById(dead.id)?.outboxStatus)
    }

    @Test
    @DisplayName("되살릴 DEAD outbox가 있는데 새 outbox를 주면 저장하지 않는다")
    fun rejectNewOutboxBesideDeadOne() = runBlocking {
        val previous = saved()
        savedOutbox(previous.id, NotificationOutboxStatus.DEAD)

        val stored = adapter.saveRequested(
            previous.republishToRequested(NOW, "republish"),
            previous,
            newOutbox(previous.id),
        )

        assertFalse(stored)
        assertUnchanged(previous, outboxCount = 1)
    }

    @Test
    @DisplayName("DEAD로 조회한 outbox가 그 사이 발행됐으면 저장하지 않는다")
    fun rejectOutboxPublishedAfterRead() = runBlocking {
        val previous = saved()
        val dead = savedOutbox(previous.id, NotificationOutboxStatus.DEAD)
        val revived = dead.recoverToPending(NOW)
        mongoTemplate.putOutbox(revived)
        assertTrue(publish(revived))

        val stored = adapter.saveRequested(previous.republishToRequested(NOW, "republish"), previous, revived)

        assertFalse(stored)
        assertUnchanged(previous, outboxCount = 1)
    }

    @Test
    @DisplayName("조회한 뒤 상태가 바뀌었거나 같은 상태로 다시 들어온 알림은 저장하지 않는다")
    fun rejectChangedNotification() = runBlocking {
        val claimed = saved()
        notificationPersistenceAdapter.claimFromRequested(claimed.id, "worker-1", NOW)
        val reentered = saved()
        mongoTemplate.save(
            mapper.toDocument(notification(NotificationStatus.REQUESTED, ENTERED_AT.plusSeconds(1), reentered.id)),
        ).block()

        listOf(claimed, reentered).forEach { previous ->
            assertFalse(
                adapter.saveRequested(previous.republishToRequested(NOW, "republish"), previous, newOutbox(previous.id)),
            )
            assertFalse(adapter.saveExpired(previous.expireToDead(NOW, "expired"), previous))
            assertEquals(emptyList(), outboxes(previous.id))
        }
        assertEquals(NotificationStatus.PROCESSING, found(claimed.id).status)
        assertEquals(ENTERED_AT.plusSeconds(1), found(reentered.id).lastTransitionAt)
    }

    @Test
    @DisplayName("기한을 넘긴 알림과 이력을 저장하고 DEAD outbox는 그대로 둔다")
    fun saveExpired() = runBlocking {
        val previous = saved()
        savedOutbox(previous.id, NotificationOutboxStatus.DEAD)

        val stored = adapter.saveExpired(previous.expireToDead(NOW, "expired"), previous)

        assertTrue(stored)
        val expired = found(previous.id)
        assertEquals(NotificationStatus.DEAD, expired.status)
        assertEquals("expired", expired.failureReason)
        assertEquals(1, historyCount(previous.id))
        assertEquals(NotificationOutboxStatus.DEAD.name, outboxes(previous.id).single().outboxStatus)
    }

    @Test
    @DisplayName("같은 알림의 재발행과 종료가 겹치면 하나만 저장되고 나머지는 false다")
    fun saveOnlyOneOfConcurrentChanges() = runBlocking {
        repeat(20) {
            val previous = saved()

            val stored = coroutineScope {
                (1..6).map { index ->
                    async(Dispatchers.IO) {
                        if (index % 2 == 0) {
                            adapter.saveExpired(previous.expireToDead(NOW, "expired"), previous)
                        } else {
                            adapter.saveRequested(
                                previous.republishToRequested(NOW, "republish"),
                                previous,
                                newOutbox(previous.id),
                            )
                        }
                    }
                }.awaitAll()
            }

            assertEquals(1, stored.count { it })
            assertEquals(1, historyCount(previous.id))
            val expectedOutboxes = if (found(previous.id).status == NotificationStatus.REQUESTED) 1 else 0
            assertEquals(expectedOutboxes, outboxes(previous.id).size)
        }
    }

    @Test
    @DisplayName("outbox 복구와 그 기록을 함께 저장한다")
    fun saveRecoveryWithOperation() = runBlocking {
        val previous = saved()
        val dead = savedOutbox(previous.id, NotificationOutboxStatus.DEAD)
        val recovered = dead.recoverToPending(NOW)
        val operation = recoveryOf(dead, recovered)

        assertTrue(adapter.saveRequested(previous.republishToRequested(NOW, "recover"), previous, recovered, operation))

        assertEquals(NotificationOutboxStatus.PENDING, outboxPersistenceAdapter.findById(dead.id)?.outboxStatus)
        assertEquals(1, historyCount(previous.id))
        assertEquals(listOf(operation.id.id.toString()), operationIds())
    }

    @Test
    @DisplayName("outbox 복구의 기록을 저장하지 못하면 복구도 저장하지 않는다")
    fun rollbackWhenOperationSaveFails() = runBlocking {
        val previous = saved()
        val dead = savedOutbox(previous.id, NotificationOutboxStatus.DEAD)
        val recovered = dead.recoverToPending(NOW)
        val failingAdapter = NotificationMongoRepublishPersistenceAdapter(
            mongoTemplate = mongoTemplate,
            notificationMapper = mapper,
            outboxMapper = outboxMapper,
            operationMapper = object : NotificationOperationDocumentMapper() {
                override fun toDocument(operation: NotificationOperation): NotificationOperationDocument {
                    throw IllegalStateException("operation save failure")
                }
            },
            transactionalOperator = transactionalOperator,
        )

        assertFailsWith<IllegalStateException> {
            failingAdapter.saveRequested(
                previous.republishToRequested(NOW, "recover"),
                previous,
                recovered,
                recoveryOf(dead, recovered),
            )
        }

        assertEquals(NotificationOutboxStatus.DEAD, outboxPersistenceAdapter.findById(dead.id)?.outboxStatus)
        assertUnchanged(previous, outboxCount = 1)
        assertEquals(emptyList(), operationIds())
    }

    @Test
    @DisplayName("outbox 복구의 조건이 어긋나면 기록도 남기지 않는다")
    fun leaveNoOperationWhenOutboxIsWaiting() = runBlocking {
        val previous = saved()
        val dead = savedOutbox(previous.id, NotificationOutboxStatus.DEAD)
        savedOutbox(previous.id, NotificationOutboxStatus.PENDING)
        val recovered = dead.recoverToPending(NOW)

        val saved = adapter.saveRequested(
            previous.republishToRequested(NOW, "recover"),
            previous,
            recovered,
            recoveryOf(dead, recovered),
        )

        assertFalse(saved)
        assertUnchanged(previous, outboxCount = 2)
        assertEquals(emptyList(), operationIds())
    }

    private fun recoveryOf(dead: NotificationOutbox, recovered: NotificationOutbox): NotificationOperation {
        return NotificationOperation.recoverOutbox(dead, recovered, ADMIN_ID, "broker recovered", NOW)
    }

    private fun operationIds(): List<String> {
        return mongoTemplate.findAll(NotificationOperationDocument::class.java).map { it.id }.collectList().block().orEmpty()
    }

    private fun assertUnchanged(previous: Notification, outboxCount: Int) = runBlocking {
        val current = found(previous.id)
        assertEquals(previous.status, current.status)
        assertEquals(previous.lastTransitionAt, current.lastTransitionAt)
        assertEquals(0, historyCount(previous.id))
        assertEquals(outboxCount, outboxes(previous.id).size)
    }

    private suspend fun publish(outbox: NotificationOutbox): Boolean {
        val claimed = assertNotNull(outboxPersistenceAdapter.claimPublishing(outbox.id, "publisher-1", NOW))
        return outboxPersistenceAdapter.finalizePublishing(
            outbox = claimed.markPublished(NOW),
            expectedClaimedAt = NOW,
            expectedClaimedBy = "publisher-1",
        )
    }

    private suspend fun found(id: NotificationId): Notification {
        return assertNotNull(notificationPersistenceAdapter.findById(id))
    }

    private fun saved(
        status: NotificationStatus = NotificationStatus.REQUESTED,
        enteredAt: Instant = ENTERED_AT,
    ): Notification {
        val notification = notification(status, enteredAt)
        mongoTemplate.save(mapper.toDocument(notification)).block()
        return notification
    }

    private fun notification(
        status: NotificationStatus,
        enteredAt: Instant,
        id: NotificationId = NotificationId.newId(),
    ): Notification {
        val processing = status == NotificationStatus.PROCESSING
        val attempts = when (status) {
            NotificationStatus.RETRY_WAIT -> 1
            NotificationStatus.DEAD -> 3
            else -> 0
        }
        return Notification.restore(
            id = id,
            requestId = "request-${id.id}",
            requester = "collector-service",
            channel = NotificationChannel.SLACK,
            recipientId = "user-1",
            message = "hello",
            origin = NotificationOrigin.NONE,
            requestedAt = ENTERED_AT.minus(Duration.ofHours(1)),
            status = status,
            failureReason = if (attempts > 0) "timeout" else null,
            updatedAt = enteredAt,
            lastTransitionAt = enteredAt,
            dispatchAttempts = attempts,
            resendCount = 0,
            resend = null,
            claimedAt = if (processing) enteredAt else null,
            claimedBy = if (processing) "worker-1" else null,
        )
    }

    private fun history(
        id: NotificationId,
        from: NotificationStatus,
        to: NotificationStatus,
        order: Long,
    ) {
        val history = NotificationHistory.record(id, from, to, ENTERED_AT.plusSeconds(order), reason = null)
        mongoTemplate.insert(mapper.toHistoryDocument(history)).block()
    }

    private fun newOutbox(notificationId: NotificationId): NotificationOutbox {
        return NotificationOutbox.create(
            notificationId = notificationId,
            topic = "notification.dispatch",
            partitionKey = "user-1",
            eventPayload = """{"id":"${UUID.randomUUID()}"}""",
            now = NOW,
        )
    }

    private suspend fun savedOutbox(
        notificationId: NotificationId,
        status: NotificationOutboxStatus,
        publishedAt: Instant = NOW,
    ): NotificationOutbox {
        val pending = newOutbox(notificationId)
        val outbox = when (status) {
            NotificationOutboxStatus.PENDING -> pending
            NotificationOutboxStatus.PUBLISHING -> pending.markPublishing(NOW, "publisher-1")
            NotificationOutboxStatus.PUBLISHED -> pending.markPublishing(NOW, "publisher-1")
                .markPublished(publishedAt)
            NotificationOutboxStatus.DEAD -> pending.markPublishing(NOW, "publisher-1")
                .recordFailure("broker down", NO_RETRY, NOW)
        }
        return mongoTemplate.putOutbox(outbox)
    }

    private fun outboxes(notificationId: NotificationId): List<NotificationOutboxDocument> {
        return mongoTemplate.find(byNotification(notificationId), NotificationOutboxDocument::class.java)
            .collectList()
            .block()
            .orEmpty()
    }

    private fun historyCount(notificationId: NotificationId): Int {
        return mongoTemplate.count(byNotification(notificationId), NotificationHistoryDocument::class.java)
            .block()
            ?.toInt()
            ?: 0
    }

    private fun byNotification(notificationId: NotificationId): Query {
        return Query.query(Criteria.where("notificationId").`is`(notificationId.id.toString()))
    }

    private companion object {
        val ENTERED_AT: Instant = NOW.minus(Duration.ofMinutes(20))
        val THRESHOLD: Instant = ENTERED_AT.plus(Duration.ofMinutes(5))
        val STALLED = listOf(
            NotificationStatus.REQUESTED,
            NotificationStatus.RETRY_WAIT,
        )
        val NO_RETRY = RetryPolicy(maxAttempts = 1, baseDelay = Duration.ofSeconds(1), maxDelay = Duration.ofSeconds(1))
    }
}
