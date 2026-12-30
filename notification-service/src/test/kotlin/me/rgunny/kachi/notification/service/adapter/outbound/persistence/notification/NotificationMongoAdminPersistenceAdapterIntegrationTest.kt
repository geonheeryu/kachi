package me.rgunny.kachi.notification.service.adapter.outbound.persistence.notification

import java.time.Instant
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlinx.coroutines.runBlocking
import me.rgunny.kachi.notification.domain.Notification
import me.rgunny.kachi.notification.domain.NotificationChannel
import me.rgunny.kachi.notification.domain.NotificationOrigin
import me.rgunny.kachi.notification.domain.NotificationStatus
import me.rgunny.kachi.notification.service.adapter.outbound.persistence.PersistenceAdapterIntegrationTest
import me.rgunny.kachi.notification.service.adapter.outbound.persistence.outbox.NotificationOutboxDocument
import me.rgunny.kachi.notification.service.fixture.NotificationServiceTestFixture.NOW
import me.rgunny.kachi.notification.service.support.MongoIndexes
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.data.mongodb.core.ReactiveMongoTemplate
import org.springframework.data.mongodb.core.query.Query

@DisplayName("NotificationMongoAdminPersistenceAdapter 통합 테스트")
class NotificationMongoAdminPersistenceAdapterIntegrationTest : PersistenceAdapterIntegrationTest() {

    @Autowired
    private lateinit var adapter: NotificationMongoAdminPersistenceAdapter

    @Autowired
    private lateinit var notificationPersistenceAdapter: NotificationMongoPersistenceAdapter

    @Autowired
    private lateinit var mongoTemplate: ReactiveMongoTemplate

    @BeforeEach
    fun cleanUp() {
        mongoTemplate.remove(Query(), NotificationOutboxDocument::class.java).block()
        mongoTemplate.remove(Query(), NotificationHistoryDocument::class.java).block()
        mongoTemplate.remove(Query(), NotificationDocument::class.java).block()
    }

    @Test
    @DisplayName("DEAD와 OUTCOME_UNKNOWN 알림을 최신 변경순으로 함께 조회한다")
    fun findUnresolved() = runBlocking {
        val oldest = notificationPersistenceAdapter.save(deadNotification("request-oldest", NOW.plusSeconds(10)))
        val unknown = notificationPersistenceAdapter.save(unknownNotification("request-unknown", NOW.plusSeconds(20)))
        val newest = notificationPersistenceAdapter.save(deadNotification("request-newest", NOW.plusSeconds(30)))
        notificationPersistenceAdapter.save(requestedNotification("request-live"))

        val result = adapter.findUnresolved(batchSize = 10)

        assertEquals(listOf(newest.id, unknown.id, oldest.id), result.map { it.id })
    }

    @Test
    @DisplayName("다시 보낸 알림은 조회하지 않는다")
    fun skipResent() = runBlocking {
        notificationPersistenceAdapter.save(
            deadNotification("request-resent", NOW).resend(NOW.plusSeconds(10), "customer request").original,
        )
        val waiting = notificationPersistenceAdapter.save(deadNotification("request-waiting", NOW))

        assertEquals(listOf(waiting.id), adapter.findUnresolved(batchSize = 10).map { it.id })
    }

    @Test
    @DisplayName("재발송 횟수가 든 index로 정렬 없이 조회한다")
    fun useResendCountIndex() = runBlocking {
        notificationPersistenceAdapter.save(deadNotification("request-1", NOW))
        val indexes = MongoIndexes(mongoTemplate)
        indexes.createDeclared(NotificationDocument::class)

        val query = unresolvedQuery(batchSize = 10)

        assertEquals(
            setOf("idx_notifications_status_resend_count_updated_at"),
            indexes.chosenFor(NotificationDocument::class, query).toSet(),
        )
        assertFalse("SORT" in indexes.stagesFor(NotificationDocument::class, query))
    }

    @Test
    @DisplayName("notification 상태 전이 history를 생성 시각 오름차순으로 조회한다")
    fun findHistories() = runBlocking {
        val notification = notificationPersistenceAdapter.save(deadNotification("request-history", NOW.plusSeconds(10)))

        val result = adapter.findHistories(notification.id, batchSize = 10)

        assertEquals(3, result.size)
        assertEquals(NotificationStatus.REQUESTED, result.first().fromStatus)
        assertEquals(NotificationStatus.DEAD, result.last().toStatus)
    }

    private fun deadNotification(requestId: String, deadAt: Instant): Notification {
        return requestedNotification(requestId)
            .markProcessing(deadAt.minusSeconds(2), "worker-1")
            .markFailed(deadAt.minusSeconds(1), "invalid recipient")
            .markDead(deadAt, "invalid recipient")
    }

    private fun unknownNotification(requestId: String, endedAt: Instant): Notification {
        return requestedNotification(requestId)
            .markProcessing(endedAt.minusSeconds(1), "worker-1")
            .markOutcomeUnknown(endedAt, "response timeout")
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
}
