package me.rgunny.kachi.notification.worker.adapter.outbound.persistence.notification

import java.time.Instant
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.runBlocking
import me.rgunny.kachi.notification.domain.Notification
import me.rgunny.kachi.notification.domain.NotificationChannel
import me.rgunny.kachi.notification.domain.NotificationOrigin
import me.rgunny.kachi.notification.domain.NotificationStatus
import me.rgunny.kachi.notification.worker.adapter.outbound.persistence.PersistenceAdapterIntegrationTest
import me.rgunny.kachi.notification.worker.adapter.outbound.persistence.notification.NotificationDocument
import me.rgunny.kachi.notification.worker.adapter.outbound.persistence.notification.NotificationHistoryDocument
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Nested
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.data.domain.Sort
import org.springframework.data.mongodb.core.ReactiveMongoTemplate
import org.springframework.data.mongodb.core.query.Criteria
import org.springframework.data.mongodb.core.query.Query

@DisplayName("worker NotificationMongoPersistenceAdapter 통합 테스트")
class NotificationMongoPersistenceAdapterIntegrationTest : PersistenceAdapterIntegrationTest() {

    @Autowired
    private lateinit var adapter: NotificationMongoPersistenceAdapter

    @Autowired
    private lateinit var mongoTemplate: ReactiveMongoTemplate

    private val requestedAt = Instant.parse("2026-06-19T00:00:00Z")

    @BeforeEach
    fun cleanUp() {
        mongoTemplate.remove(Query(), NotificationDocument::class.java).block()
        mongoTemplate.remove(Query(), NotificationHistoryDocument::class.java).block()
    }

    @Nested
    @DisplayName("save/find")
    inner class SaveFind {

        @Test
        @DisplayName("Notification aggregate를 저장하고 id/requestId로 조회한다")
        fun saveAndFind() = runBlocking {
            val notification = notification()

            val saved = adapter.save(notification)

            assertEquals(notification.id, saved.id)
            assertNotNull(adapter.findById(notification.id))
            assertEquals(notification.id, adapter.findByRequestId("request-1")?.id)
        }

        @Test
        @DisplayName("story 출처의 storyId·version·keywords·수집 시각을 저장하고 복원한다")
        fun saveAndFindStoryOrigin() = runBlocking {
            val origin = NotificationOrigin(
                summaryId = "summary-1",
                storyId = "story-1",
                version = 2,
                keywords = listOf("tesla", "nvidia"),
                userId = "user-1",
                earliestCollectedAt = requestedAt.minusSeconds(600),
            )
            val notification = notification(origin = origin)

            adapter.save(notification)

            assertEquals(origin, adapter.findById(notification.id)?.origin)
        }
    }

    @Nested
    @DisplayName("findStaleProcessing()")
    inner class FindStaleProcessing {

        @Test
        @DisplayName("threshold보다 오래된 PROCESSING 알림만 조회한다")
        fun findStaleProcessing() = runBlocking {
            val stale = notification(requestId = "stale")
                .markProcessing(Instant.parse("2026-06-19T00:00:20Z"), "worker-1")
            val fresh = notification(requestId = "fresh")
                .markProcessing(Instant.parse("2026-06-19T00:00:50Z"), "worker-1")
            val sent = notification(requestId = "sent")
                .markProcessing(Instant.parse("2026-06-19T00:00:15Z"), "worker-1")
                .markSent(Instant.parse("2026-06-19T00:00:20Z"))
            adapter.save(stale)
            adapter.save(fresh)
            adapter.save(sent)

            val result = adapter.findStaleProcessing(
                threshold = Instant.parse("2026-06-19T00:00:30Z"),
                batchSize = 10,
            )

            assertEquals(listOf(stale.id), result.map { it.id })
        }
    }

    @Nested
    @DisplayName("claimFromRequested()")
    inner class ClaimFromRequested {

        @Test
        @DisplayName("REQUESTED 상태를 PROCESSING으로 원자 claim하고 저장한다")
        fun claimRequested() = runBlocking {
            val notification = notification()
            val claimedAt = requestedAt.plusSeconds(20)
            adapter.save(notification)

            val claimed = adapter.claimFromRequested(notification.id, "worker-1", claimedAt)

            assertNotNull(claimed)
            assertEquals(NotificationStatus.PROCESSING, claimed.status)
            assertEquals(claimedAt, claimed.updatedAt)
            assertEquals(claimedAt, claimed.lastTransitionAt)
            assertEquals(claimedAt, claimed.claimedAt)
            assertEquals("worker-1", claimed.claimedBy)
            assertEquals(NotificationStatus.PROCESSING.name, findDocument(notification)?.status)
        }

        @Test
        @DisplayName("claim은 REQUESTED에서 PROCESSING으로 가는 이력 하나를 남긴다")
        fun claimRequestedRecordsHistory() = runBlocking {
            val notification = notification()
            adapter.save(notification)

            adapter.claimFromRequested(notification.id, "worker-1", requestedAt.plusSeconds(20))

            val histories = findHistories(notification)
            assertEquals(1, histories.size)
            assertEquals(NotificationStatus.REQUESTED.name, histories.single().fromStatus)
            assertEquals(NotificationStatus.PROCESSING.name, histories.single().toStatus)
        }

        @Test
        @DisplayName("이미 claim된 알림의 두 번째 claim은 null이다")
        fun secondClaimRequestedIsNull() = runBlocking {
            val notification = notification()
            val claimedAt = requestedAt.plusSeconds(20)
            adapter.save(notification)

            adapter.claimFromRequested(notification.id, "worker-1", claimedAt)
            val secondClaim = adapter.claimFromRequested(notification.id, "worker-2", claimedAt)

            assertNull(secondClaim)
            assertEquals("worker-1", findDocument(notification)?.claimedBy)
        }

        @Test
        @DisplayName("동시 claim은 하나만 성공한다")
        fun claimRequestedConcurrently() = runBlocking {
            val notification = notification()
            val claimedAt = requestedAt.plusSeconds(20)
            adapter.save(notification)

            val results = (1..10).map { index ->
                async {
                    adapter.claimFromRequested(notification.id, "worker-$index", claimedAt)
                }
            }.awaitAll()

            assertEquals(1, results.count { it != null })
            assertEquals(9, results.count { it == null })
        }

        @Test
        @DisplayName("REQUESTED가 아닌 상태는 claim하지 않고 알림을 바꾸지 않는다")
        fun skipNotRequested() = runBlocking {
            val processing = notification(requestId = "processing")
                .markProcessing(requestedAt.plusSeconds(10), "worker-1")
            val sent = notification(requestId = "sent")
                .markProcessing(requestedAt.plusSeconds(10), "worker-1")
                .markSent(requestedAt.plusSeconds(20))
            adapter.save(processing)
            adapter.save(sent)
            val processingBefore = findDocument(processing)
            val sentBefore = findDocument(sent)

            val claimedProcessing = adapter.claimFromRequested(processing.id, "worker-2", requestedAt.plusSeconds(30))
            val claimedSent = adapter.claimFromRequested(sent.id, "worker-2", requestedAt.plusSeconds(30))

            assertNull(claimedProcessing)
            assertNull(claimedSent)
            assertEquals(processingBefore, findDocument(processing))
            assertEquals(sentBefore, findDocument(sent))
            assertEquals(1, findHistories(processing).size)
            assertEquals(2, findHistories(sent).size)
        }
    }

    @Nested
    @DisplayName("claimFromRetryWait()")
    inner class ClaimFromRetryWait {

        @Test
        @DisplayName("RETRY_WAIT 상태만 PROCESSING으로 원자 claim한다")
        fun claimRetryWait() = runBlocking {
            val notification = notification()
                .markProcessing(Instant.parse("2026-06-19T00:00:20Z"), "worker-1")
                .markFailed(Instant.parse("2026-06-19T00:00:30Z"), "temporary failure")
                .markRetryWait(Instant.parse("2026-06-19T00:00:40Z"), "temporary failure")
            val claimedAt = Instant.parse("2026-06-19T00:00:50Z")
            adapter.save(notification)

            val claimed = adapter.claimFromRetryWait(notification.id, "worker-2", claimedAt)

            assertNotNull(claimed)
            assertEquals(NotificationStatus.PROCESSING, claimed.status)
            assertEquals(claimedAt, claimed.updatedAt)
            assertEquals(claimedAt, claimed.claimedAt)
            assertEquals("worker-2", claimed.claimedBy)
            val histories = findHistories(notification)
            assertEquals(4, histories.size)
            assertEquals(NotificationStatus.RETRY_WAIT.name, histories.last().fromStatus)
            assertEquals(NotificationStatus.PROCESSING.name, histories.last().toStatus)
        }

        @Test
        @DisplayName("RETRY_WAIT이 아닌 상태는 claim하지 않는다")
        fun skipNotRetryWait() = runBlocking {
            val notification = notification()
                .markProcessing(Instant.parse("2026-06-19T00:00:20Z"), "worker-1")
                .markSent(Instant.parse("2026-06-19T00:00:30Z"))
            adapter.save(notification)

            val claimed = adapter.claimFromRetryWait(
                notification.id,
                "worker-2",
                Instant.parse("2026-06-19T00:00:40Z"),
            )

            assertNull(claimed)
        }
    }

    private fun notification(
        requestId: String = "request-1",
        origin: NotificationOrigin = NotificationOrigin.NONE,
    ): Notification {
        return Notification.request(
            requestId = requestId,
            requester = "collector-service",
            channel = NotificationChannel.SLACK,
            recipientId = "user-1",
            message = "hello",
            origin = origin,
            now = requestedAt,
        )
    }

    private fun findDocument(notification: Notification): NotificationDocument? {
        return mongoTemplate.findById(notification.id.id.toString(), NotificationDocument::class.java)
            .block()
    }

    private fun findHistories(notification: Notification): List<NotificationHistoryDocument> {
        val query = Query.query(Criteria.where("notificationId").`is`(notification.id.id.toString()))
            .with(Sort.by(Sort.Order.asc("createdAt")))

        return mongoTemplate.find(query, NotificationHistoryDocument::class.java)
            .collectList()
            .block() ?: emptyList()
    }
}
