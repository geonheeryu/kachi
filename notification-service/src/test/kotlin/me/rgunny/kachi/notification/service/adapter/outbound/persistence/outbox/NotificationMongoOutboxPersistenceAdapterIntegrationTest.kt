package me.rgunny.kachi.notification.service.adapter.outbound.persistence.outbox

import java.time.Duration
import java.time.Instant
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.runBlocking
import me.rgunny.kachi.notification.domain.Notification
import me.rgunny.kachi.notification.domain.NotificationChannel
import me.rgunny.kachi.notification.domain.NotificationId
import me.rgunny.kachi.notification.domain.NotificationOrigin
import me.rgunny.kachi.notification.domain.NotificationOutbox
import me.rgunny.kachi.notification.domain.NotificationOutboxStatus
import me.rgunny.kachi.notification.domain.NotificationStatus
import me.rgunny.kachi.notification.domain.retry.RetryPolicy
import me.rgunny.kachi.notification.service.adapter.outbound.persistence.PersistenceAdapterIntegrationTest
import me.rgunny.kachi.notification.service.adapter.outbound.persistence.notification.NotificationDocument
import me.rgunny.kachi.notification.service.adapter.outbound.persistence.notification.NotificationHistoryDocument
import me.rgunny.kachi.notification.service.adapter.outbound.persistence.notification.NotificationMongoPersistenceAdapter
import me.rgunny.kachi.notification.service.adapter.outbound.persistence.outbox.NotificationOutboxDocument
import me.rgunny.kachi.notification.service.support.putOutbox
import me.rgunny.kachi.notification.service.support.MongoIndexes
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Nested
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.data.mongodb.core.ReactiveMongoTemplate
import org.springframework.data.mongodb.core.query.Criteria
import org.springframework.data.mongodb.core.query.Query

@DisplayName("NotificationMongoOutboxPersistenceAdapter 통합 테스트")
class NotificationMongoOutboxPersistenceAdapterIntegrationTest : PersistenceAdapterIntegrationTest() {

    @Autowired
    private lateinit var adapter: NotificationMongoOutboxPersistenceAdapter

    @Autowired
    private lateinit var notificationPersistenceAdapter: NotificationMongoPersistenceAdapter

    @Autowired
    private lateinit var mongoTemplate: ReactiveMongoTemplate

    private val createdAt = Instant.parse("2026-06-16T00:00:00Z")
    private val claimedAt = createdAt.plusSeconds(9)
    private val transitionAt = createdAt.plusSeconds(10)

    @BeforeEach
    fun cleanUp() {
        mongoTemplate.remove(Query(), NotificationOutboxDocument::class.java).block()
        mongoTemplate.remove(Query(), NotificationDocument::class.java).block()
        mongoTemplate.remove(Query(), NotificationHistoryDocument::class.java).block()
    }

    @Nested
    @DisplayName("findById()")
    inner class FindById {

        @Test
        @DisplayName("저장된 outbox를 식별자로 조회한다")
        fun findOutbox() = runBlocking {
            val outbox = mongoTemplate.putOutbox(outbox())

            val found = adapter.findById(outbox.id)

            assertNotNull(found)
            assertEquals(outbox.id, found.id)
            assertEquals(NotificationOutboxStatus.PENDING, found.outboxStatus)
        }
    }

    @Nested
    @DisplayName("findPublishable()")
    inner class FindPublishable {

        @Test
        @DisplayName("PENDING이고 nextRetryAt이 지난 outbox만 조회한다")
        fun findPublishable() = runBlocking {
            val due = outbox(partitionKey = "due")
            val publishing = outbox(partitionKey = "publishing")
                .markPublishing(Instant.parse("2026-06-16T00:00:01Z"), "publisher-1")
            mongoTemplate.putOutbox(due)
            mongoTemplate.putOutbox(publishing)

            val result = adapter.findPublishable(Instant.parse("2026-06-16T00:00:10Z"), 10)

            assertEquals(listOf(due.id), result.map { it.id })
        }
    }

    @Nested
    @DisplayName("findDead()")
    inner class FindDead {

        @Test
        @DisplayName("DEAD outbox만 조회한다")
        fun findDead() = runBlocking {
            val dead = outbox(partitionKey = "dead")
                .markPublishing(Instant.parse("2026-06-16T00:00:01Z"), "publisher-1")
                .recordFailure(
                    reason = "broker-down",
                    retryPolicy = RetryPolicy(
                        maxAttempts = 1,
                        baseDelay = Duration.ofSeconds(1),
                        maxDelay = Duration.ofSeconds(1),
                    ),
                    now = Instant.parse("2026-06-16T00:00:02Z"),
                )
            val pending = outbox(partitionKey = "pending")
            mongoTemplate.putOutbox(dead)
            mongoTemplate.putOutbox(pending)

            val result = adapter.findDead(batchSize = 10)

            assertEquals(listOf(dead.id), result.map { it.id })
        }
    }

    @Nested
    @DisplayName("findOldestCreatedAt()")
    inner class FindOldestCreatedAt {

        @Test
        @DisplayName("claim 여부에 상관없이 가장 먼저 만든 행의 생성 시각을 찾는다")
        fun findOldestAmongStatuses() = runBlocking {
            mongoTemplate.putOutbox(outbox(now = createdAt.minusSeconds(100)))
            mongoTemplate.putOutbox(outbox(now = createdAt.minusSeconds(300)).markPublishing(claimedAt, PUBLISHER))

            assertEquals(createdAt.minusSeconds(300), adapter.findOldestCreatedAt(UNPUBLISHED))
        }

        @Test
        @DisplayName("고른 상태의 행이 없으면 null이다")
        fun returnNullWithoutMatchingStatus() = runBlocking {
            mongoTemplate.putOutbox(deadOutbox())

            assertNull(adapter.findOldestCreatedAt(UNPUBLISHED))
        }

        @Test
        @DisplayName("상태와 생성 시각 index로 정렬 없이 찾는다")
        fun useStatusCreatedAtIndex() = runBlocking {
            mongoTemplate.putOutbox(outbox())
            mongoTemplate.putOutbox(deadOutbox())
            val indexes = MongoIndexes(mongoTemplate)
            indexes.createDeclared(NotificationOutboxDocument::class)

            val query = oldestCreatedQuery(UNPUBLISHED)

            assertEquals(
                setOf("idx_notification_outboxes_status_created_at_id"),
                indexes.chosenFor(NotificationOutboxDocument::class, query).toSet(),
            )
            assertFalse("SORT" in indexes.stagesFor(NotificationOutboxDocument::class, query))
        }
    }

    @Nested
    @DisplayName("countDead()")
    inner class CountDead {

        private val statuses = setOf(NotificationStatus.REQUESTED, NotificationStatus.DEAD)

        @Test
        @DisplayName("고른 상태의 알림이 가리키는 DEAD 행만 센다")
        fun countDeadOfMatchingNotifications() = runBlocking {
            val requested = notificationPersistenceAdapter.save(notificationAhead(NotificationStatus.REQUESTED))
            val dead = notificationPersistenceAdapter.save(notificationAhead(NotificationStatus.DEAD))
            val sent = notificationPersistenceAdapter.save(notificationAhead(NotificationStatus.SENT))
            mongoTemplate.putOutbox(deadOutbox(requested.id))
            mongoTemplate.putOutbox(deadOutbox(dead.id))
            mongoTemplate.putOutbox(deadOutbox(sent.id))
            claimedOutbox(requested.id)

            assertEquals(2, adapter.countDead(statuses))
        }

        @Test
        @DisplayName("셀 행이 없으면 0이다")
        fun returnZeroWithoutRow() = runBlocking {
            assertEquals(0, adapter.countDead(statuses))
        }
    }

    @Nested
    @DisplayName("claimPublishing()")
    inner class ClaimPublishing {

        @Test
        @DisplayName("PENDING outbox만 PUBLISHING으로 원자 claim한다")
        fun claimPublishing() = runBlocking {
            val outbox = outbox()
            val claimedAt = Instant.parse("2026-06-16T00:00:10Z")
            mongoTemplate.putOutbox(outbox)

            val claimed = adapter.claimPublishing(outbox.id, "publisher-1", claimedAt)
            val secondClaim = adapter.claimPublishing(outbox.id, "publisher-2", claimedAt)

            assertNotNull(claimed)
            assertEquals(NotificationOutboxStatus.PUBLISHING, claimed.outboxStatus)
            assertEquals(claimedAt, claimed.claimedAt)
            assertEquals("publisher-1", claimed.claimedBy)
            assertNull(secondClaim)
        }

        @Test
        @DisplayName("nextRetryAt이 아직 도래하지 않은 PENDING outbox는 claim하지 않는다")
        fun doNotClaimBeforeNextRetryAt() = runBlocking {
            val claimAt = Instant.parse("2026-06-16T00:00:10Z")
            val outbox = outbox()
                .markPublishing(createdAt.plusSeconds(1), "publisher-1")
                .recordFailure(
                    reason = "broker-timeout",
                    retryPolicy = RetryPolicy(
                        maxAttempts = 3,
                        baseDelay = Duration.ofMinutes(1),
                        maxDelay = Duration.ofMinutes(1),
                    ),
                    now = createdAt,
                )
            mongoTemplate.putOutbox(outbox)

            val claimed = adapter.claimPublishing(outbox.id, "publisher-2", claimAt)

            assertNull(claimed)
            assertEquals(NotificationOutboxStatus.PENDING, adapter.findById(outbox.id)?.outboxStatus)
        }
    }

    @Nested
    @DisplayName("findStalePublishing()")
    inner class FindStalePublishing {

        @Test
        @DisplayName("threshold보다 오래된 PUBLISHING outbox만 조회한다")
        fun findStalePublishing() = runBlocking {
            val stale = outbox(partitionKey = "stale")
                .markPublishing(Instant.parse("2026-06-16T00:00:10Z"), "publisher-1")
            val fresh = outbox(partitionKey = "fresh")
                .markPublishing(Instant.parse("2026-06-16T00:00:50Z"), "publisher-1")
            mongoTemplate.putOutbox(stale)
            mongoTemplate.putOutbox(fresh)

            val result = adapter.findStalePublishing(
                threshold = Instant.parse("2026-06-16T00:00:30Z"),
                batchSize = 10,
            )

            assertEquals(listOf(stale.id), result.map { it.id })
        }
    }

    @Nested
    @DisplayName("finalizePublishing()")
    inner class FinalizePublishing {

        @Test
        @DisplayName("claim이 그대로면 발행 성공을 확정한다")
        fun finalizePublished() = runBlocking {
            val claimed = claimedOutbox(NotificationId.newId())

            val finalized = adapter.finalizePublishing(
                outbox = claimed.markPublished(transitionAt),
                expectedClaimedAt = claimedAt,
                expectedClaimedBy = PUBLISHER,
            )

            val saved = adapter.findById(claimed.id)
            assertTrue(finalized)
            assertNotNull(saved)
            assertEquals(NotificationOutboxStatus.PUBLISHED, saved.outboxStatus)
            assertEquals(transitionAt, saved.publishedAt)
            assertNull(saved.claimedAt)
            assertNull(saved.claimedBy)
        }

        @Test
        @DisplayName("다른 publisher가 회수해 claimedBy가 바뀌었으면 발행 결과를 반영하지 않는다")
        fun ignoreWhenClaimedByChanged() = runBlocking {
            val claimed = claimedOutbox(NotificationId.newId())

            val finalized = adapter.finalizePublishing(
                outbox = claimed.markPublished(transitionAt),
                expectedClaimedAt = claimedAt,
                expectedClaimedBy = "publisher-2",
            )

            assertFalse(finalized)
            assertStillClaimed(claimed)
        }

        @Test
        @DisplayName("회수 후 다시 claim되어 claimedAt이 바뀌었으면 발행 결과를 반영하지 않는다")
        fun ignoreWhenClaimedAtChanged() = runBlocking {
            val claimed = claimedOutbox(NotificationId.newId())

            val finalized = adapter.finalizePublishing(
                outbox = claimed.markPublished(transitionAt),
                expectedClaimedAt = claimedAt.minusSeconds(5),
                expectedClaimedBy = PUBLISHER,
            )

            assertFalse(finalized)
            assertStillClaimed(claimed)
        }

        @Test
        @DisplayName("이미 PENDING으로 회수된 outbox에는 늦게 도착한 발행 결과를 반영하지 않는다")
        fun ignoreWhenAlreadyRecovered() = runBlocking {
            val claimed = claimedOutbox(NotificationId.newId())
            // 다음 tick이 timeout으로 회수해 PENDING으로 되돌린 상태
            mongoTemplate.putOutbox(
                claimed.recordFailure(
                    reason = "publishing-timeout",
                    retryPolicy = retryPolicy(maxAttempts = 3),
                    now = transitionAt.minusSeconds(1),
                )
            )

            val finalized = adapter.finalizePublishing(
                outbox = claimed.markPublished(transitionAt),
                expectedClaimedAt = claimedAt,
                expectedClaimedBy = PUBLISHER,
            )

            val saved = adapter.findById(claimed.id)
            assertFalse(finalized)
            assertNotNull(saved)
            assertEquals(NotificationOutboxStatus.PENDING, saved.outboxStatus)
            assertEquals("publishing-timeout", saved.lastError)
        }

        @Test
        @DisplayName("재시도 한도 안의 발행 실패를 PENDING으로 확정한다")
        fun finalizeRetryableFailure() = runBlocking {
            val claimed = claimedOutbox(NotificationId.newId())
            val failed = claimed.recordFailure(
                reason = "broker-down",
                retryPolicy = retryPolicy(maxAttempts = 3),
                now = transitionAt,
            )

            val finalized = adapter.finalizePublishing(
                outbox = failed,
                expectedClaimedAt = claimedAt,
                expectedClaimedBy = PUBLISHER,
            )

            val saved = adapter.findById(claimed.id)
            assertTrue(finalized)
            assertNotNull(saved)
            assertEquals(NotificationOutboxStatus.PENDING, saved.outboxStatus)
            assertEquals(1, saved.retryCount)
            assertEquals("broker-down", saved.lastError)
            assertEquals(failed.nextRetryAt, saved.nextRetryAt)
            assertNull(saved.claimedAt)
            assertNull(saved.claimedBy)
        }

        @Test
        @DisplayName("재시도 한도에 닿은 발행 실패를 DEAD로 확정한다")
        fun finalizeExhaustedFailure() = runBlocking {
            val claimed = claimedOutbox(NotificationId.newId())

            val finalized = adapter.finalizePublishing(
                outbox = claimed.recordFailure(
                    reason = "broker-down",
                    retryPolicy = retryPolicy(maxAttempts = 1),
                    now = transitionAt,
                ),
                expectedClaimedAt = claimedAt,
                expectedClaimedBy = PUBLISHER,
            )

            val saved = adapter.findById(claimed.id)
            assertTrue(finalized)
            assertNotNull(saved)
            assertEquals(NotificationOutboxStatus.DEAD, saved.outboxStatus)
            assertEquals(1, saved.retryCount)
            assertEquals("broker-down", saved.lastError)
            assertNull(saved.claimedAt)
            assertNull(saved.claimedBy)
        }

        @Test
        @DisplayName("worker가 알림을 PROCESSING으로 claim한 뒤에도 발행 성공을 확정하고 알림은 건드리지 않는다")
        fun finalizePublishedWhenNotificationProcessing() = runBlocking {
            assertPublishedWithoutTouchingNotification(NotificationStatus.PROCESSING)
        }

        @Test
        @DisplayName("worker가 알림을 SENT로 확정한 뒤에도 발행 성공을 확정하고 알림은 건드리지 않는다")
        fun finalizePublishedWhenNotificationSent() = runBlocking {
            assertPublishedWithoutTouchingNotification(NotificationStatus.SENT)
        }

        @Test
        @DisplayName("worker가 알림을 PROCESSING으로 claim한 뒤에도 stale 회수 실패를 확정하고 알림은 건드리지 않는다")
        fun finalizeStaleFailureWhenNotificationProcessing() = runBlocking {
            assertStaleFailureWithoutTouchingNotification(NotificationStatus.PROCESSING)
        }

        @Test
        @DisplayName("worker가 알림을 SENT로 확정한 뒤에도 stale 회수 실패를 확정하고 알림은 건드리지 않는다")
        fun finalizeStaleFailureWhenNotificationSent() = runBlocking {
            assertStaleFailureWithoutTouchingNotification(NotificationStatus.SENT)
        }

        @Test
        @DisplayName("알림이 없는 outbox도 발행 성공을 확정한다")
        fun finalizePublishedWithoutNotification() = runBlocking {
            val notificationId = NotificationId.newId()
            val claimed = claimedOutbox(notificationId)

            val finalized = adapter.finalizePublishing(
                outbox = claimed.markPublished(transitionAt),
                expectedClaimedAt = claimedAt,
                expectedClaimedBy = PUBLISHER,
            )

            assertTrue(finalized)
            assertEquals(NotificationOutboxStatus.PUBLISHED, adapter.findById(claimed.id)?.outboxStatus)
            assertNull(findNotificationDocument(notificationId))
        }

        private suspend fun assertPublishedWithoutTouchingNotification(notificationStatus: NotificationStatus) {
            val notification = notificationPersistenceAdapter.save(notificationAhead(notificationStatus))
            val claimed = claimedOutbox(notification.id)
            val documentBefore = findNotificationDocument(notification.id)
            val historiesBefore = countHistories(notification.id)

            val finalized = adapter.finalizePublishing(
                outbox = claimed.markPublished(transitionAt),
                expectedClaimedAt = claimedAt,
                expectedClaimedBy = PUBLISHER,
            )

            assertTrue(finalized)
            assertEquals(NotificationOutboxStatus.PUBLISHED, adapter.findById(claimed.id)?.outboxStatus)
            assertNotNull(documentBefore)
            assertEquals(documentBefore, findNotificationDocument(notification.id))
            assertEquals(historiesBefore, countHistories(notification.id))
        }

        private suspend fun assertStaleFailureWithoutTouchingNotification(notificationStatus: NotificationStatus) {
            val notification = notificationPersistenceAdapter.save(notificationAhead(notificationStatus))
            val claimed = claimedOutbox(notification.id)
            val documentBefore = findNotificationDocument(notification.id)
            val historiesBefore = countHistories(notification.id)

            val finalized = adapter.finalizePublishing(
                outbox = claimed.recordFailure(
                    reason = "publishing-timeout",
                    retryPolicy = retryPolicy(maxAttempts = 3),
                    now = transitionAt,
                ),
                expectedClaimedAt = claimedAt,
                expectedClaimedBy = PUBLISHER,
            )

            assertTrue(finalized)
            assertEquals(NotificationOutboxStatus.PENDING, adapter.findById(claimed.id)?.outboxStatus)
            assertNotNull(documentBefore)
            assertEquals(documentBefore, findNotificationDocument(notification.id))
            assertEquals(historiesBefore, countHistories(notification.id))
        }

        private suspend fun assertStillClaimed(claimed: NotificationOutbox) {
            val saved = adapter.findById(claimed.id)

            assertNotNull(saved)
            assertEquals(NotificationOutboxStatus.PUBLISHING, saved.outboxStatus)
            assertEquals(claimedAt, saved.claimedAt)
            assertEquals(PUBLISHER, saved.claimedBy)
        }
    }

    private fun deadOutbox(notificationId: NotificationId = NotificationId.newId()): NotificationOutbox {
        return outbox(notificationId = notificationId)
            .markPublishing(claimedAt, PUBLISHER)
            .recordFailure(reason = "broker-down", retryPolicy = retryPolicy(maxAttempts = 1), now = transitionAt)
    }

    private fun outbox(
        partitionKey: String = "user-1",
        now: Instant = createdAt,
        notificationId: NotificationId = NotificationId.newId(),
    ): NotificationOutbox {
        return NotificationOutbox.create(
            notificationId = notificationId,
            topic = "notification.dispatch",
            partitionKey = partitionKey,
            eventPayload = """{"notificationId":"n1"}""",
            now = now,
        )
    }

    private suspend fun claimedOutbox(notificationId: NotificationId): NotificationOutbox {
        val outbox = NotificationOutbox.create(
            notificationId = notificationId,
            topic = "notification.dispatch",
            partitionKey = "user-1",
            eventPayload = """{"notificationId":"${notificationId.id}"}""",
            now = createdAt,
        )
        mongoTemplate.putOutbox(outbox)

        return adapter.claimPublishing(outbox.id, PUBLISHER, claimedAt)!!
    }

    private fun notificationAhead(status: NotificationStatus): Notification {
        val processing = status == NotificationStatus.PROCESSING

        return Notification.restore(
            id = NotificationId.newId(),
            requestId = "request-${status.name.lowercase()}",
            requester = "collector-service",
            channel = NotificationChannel.SLACK,
            recipientId = "user-1",
            message = "hello",
            origin = NotificationOrigin.NONE,
            requestedAt = createdAt,
            status = status,
            failureReason = null,
            updatedAt = claimedAt,
            lastTransitionAt = claimedAt,
            dispatchAttempts = if (processing) 0 else 1,
            resendCount = 0,
            resend = null,
            claimedAt = if (processing) claimedAt else null,
            claimedBy = if (processing) "worker-1" else null,
        )
    }

    private fun retryPolicy(maxAttempts: Int): RetryPolicy {
        return RetryPolicy(
            maxAttempts = maxAttempts,
            baseDelay = Duration.ofSeconds(10),
            maxDelay = Duration.ofMinutes(1),
        )
    }

    private fun findNotificationDocument(notificationId: NotificationId): NotificationDocument? {
        return mongoTemplate.findById(notificationId.id.toString(), NotificationDocument::class.java).block()
    }

    private fun countHistories(notificationId: NotificationId): Long {
        val query = Query.query(Criteria.where("notificationId").`is`(notificationId.id.toString()))

        return mongoTemplate.count(query, NotificationHistoryDocument::class.java).block()!!
    }

    private companion object {
        const val PUBLISHER = "publisher-1"
        val UNPUBLISHED = setOf(NotificationOutboxStatus.PENDING, NotificationOutboxStatus.PUBLISHING)
    }
}
