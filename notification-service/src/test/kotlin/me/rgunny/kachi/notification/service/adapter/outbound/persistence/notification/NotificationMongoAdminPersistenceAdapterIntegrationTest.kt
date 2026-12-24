package me.rgunny.kachi.notification.service.adapter.outbound.persistence.notification

import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlinx.coroutines.runBlocking
import me.rgunny.kachi.notification.domain.Notification
import me.rgunny.kachi.notification.domain.NotificationChannel
import me.rgunny.kachi.notification.domain.NotificationId
import me.rgunny.kachi.notification.domain.NotificationOrigin
import me.rgunny.kachi.notification.domain.NotificationOutbox
import me.rgunny.kachi.notification.domain.NotificationStatus
import me.rgunny.kachi.notification.service.adapter.outbound.persistence.PersistenceAdapterIntegrationTest
import me.rgunny.kachi.notification.service.adapter.outbound.persistence.notification.NotificationDocument
import me.rgunny.kachi.notification.service.adapter.outbound.persistence.notification.NotificationHistoryDocument
import me.rgunny.kachi.notification.service.adapter.outbound.persistence.outbox.NotificationMongoOutboxPersistenceAdapter
import me.rgunny.kachi.notification.service.adapter.outbound.persistence.outbox.NotificationOutboxDocument
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.data.mongodb.core.ReactiveMongoTemplate
import org.springframework.data.mongodb.core.query.Criteria
import org.springframework.data.mongodb.core.query.Query

@DisplayName("NotificationMongoAdminPersistenceAdapter 통합 테스트")
class NotificationMongoAdminPersistenceAdapterIntegrationTest : PersistenceAdapterIntegrationTest() {

    @Autowired
    private lateinit var adapter: NotificationMongoAdminPersistenceAdapter

    @Autowired
    private lateinit var notificationPersistenceAdapter: NotificationMongoPersistenceAdapter

    @Autowired
    private lateinit var outboxPersistenceAdapter: NotificationMongoOutboxPersistenceAdapter

    @Autowired
    private lateinit var mongoTemplate: ReactiveMongoTemplate

    @BeforeEach
    fun cleanUp() {
        mongoTemplate.remove(Query(), NotificationOutboxDocument::class.java).block()
        mongoTemplate.remove(Query(), NotificationHistoryDocument::class.java).block()
        mongoTemplate.remove(Query(), NotificationDocument::class.java).block()
    }

    @Test
    @DisplayName("DEAD notification 목록을 최신 변경순으로 조회한다")
    fun findDead() = runBlocking {
        val older = notificationPersistenceAdapter.save(deadNotification("request-old", NOW.plusSeconds(10)))
        val newer = notificationPersistenceAdapter.save(deadNotification("request-new", NOW.plusSeconds(20)))
        notificationPersistenceAdapter.save(requestedNotification("request-live"))

        val result = adapter.findDead(batchSize = 10)

        assertEquals(listOf(newer.id, older.id), result.map { it.id })
    }

    @Test
    @DisplayName("notification 상태 전이 history를 생성 시각 오름차순으로 조회한다")
    fun findHistories() = runBlocking {
        val notification = notificationPersistenceAdapter.save(deadNotification("request-history", NOW.plusSeconds(10)))

        val result = adapter.findHistories(notification.id, batchSize = 10)

        assertEquals(4, result.size)
        assertEquals(NotificationStatus.REQUESTED, result.first().fromStatus)
        assertEquals(NotificationStatus.DEAD, result.last().toStatus)
    }

    private fun deadNotification(requestId: String, deadAt: java.time.Instant): Notification {
        return requestedNotification(requestId)
            .markPublished(deadAt.minusSeconds(3))
            .markProcessing(deadAt.minusSeconds(2), "worker-1")
            .markFailed(deadAt.minusSeconds(1), "invalid recipient")
            .markDead(deadAt, "invalid recipient")
    }

    private fun requestedNotification(requestId: String = "request-1"): Notification {
        return Notification.request(
            requestId = requestId,
            requester = "collector-service",
            channel = NotificationChannel.SLACK,
            recipientId = "user-1",
            message = "hello",
            origin = NotificationOrigin.NONE,
            now = NOW,
        )
    }

    private companion object {
        val NOW = java.time.Instant.parse("2026-07-13T00:00:00Z")
    }
}
