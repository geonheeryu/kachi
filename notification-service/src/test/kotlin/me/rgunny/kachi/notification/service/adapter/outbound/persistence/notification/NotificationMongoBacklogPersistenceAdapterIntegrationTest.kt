package me.rgunny.kachi.notification.service.adapter.outbound.persistence.notification

import java.time.Instant
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlinx.coroutines.runBlocking
import me.rgunny.kachi.notification.domain.Notification
import me.rgunny.kachi.notification.domain.NotificationChannel
import me.rgunny.kachi.notification.domain.NotificationOrigin
import me.rgunny.kachi.notification.domain.NotificationStatus
import me.rgunny.kachi.notification.service.adapter.outbound.persistence.PersistenceAdapterIntegrationTest
import me.rgunny.kachi.notification.service.fixture.NotificationServiceTestFixture.NOW
import me.rgunny.kachi.notification.service.support.MongoIndexes
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.data.mongodb.core.ReactiveMongoTemplate
import org.springframework.data.mongodb.core.query.Query

@DisplayName("NotificationMongoBacklogPersistenceAdapter 통합 테스트")
class NotificationMongoBacklogPersistenceAdapterIntegrationTest : PersistenceAdapterIntegrationTest() {

    @Autowired
    private lateinit var adapter: NotificationMongoBacklogPersistenceAdapter

    @Autowired
    private lateinit var notificationPersistenceAdapter: NotificationMongoPersistenceAdapter

    @Autowired
    private lateinit var mongoTemplate: ReactiveMongoTemplate

    @BeforeEach
    fun cleanUp() {
        mongoTemplate.remove(Query(), NotificationDocument::class.java).block()
        mongoTemplate.remove(Query(), NotificationHistoryDocument::class.java).block()
    }

    @Test
    @DisplayName("고른 상태의 알림만 세고 그 가운데 가장 이른 전이 시각을 찾는다")
    fun readOnlyMatchingStatus() = runBlocking {
        save("request-1", NOW.minusSeconds(100))
        save("request-2", NOW.minusSeconds(300))
        notificationPersistenceAdapter.save(
            requested("request-3", NOW.minusSeconds(900)).markProcessing(NOW.minusSeconds(800), "worker-1")
        )

        assertEquals(2, adapter.countByStatus(NotificationStatus.REQUESTED))
        assertEquals(NOW.minusSeconds(300), adapter.findOldestTransitionAt(NotificationStatus.REQUESTED))
        assertEquals(NOW.minusSeconds(800), adapter.findOldestTransitionAt(NotificationStatus.PROCESSING))
    }

    @Test
    @DisplayName("고른 상태의 알림이 없으면 0과 null이다")
    fun returnNothingWithoutMatchingStatus() = runBlocking {
        save("request-1", NOW)

        assertEquals(0, adapter.countByStatus(NotificationStatus.DEAD))
        assertNull(adapter.findOldestTransitionAt(NotificationStatus.DEAD))
    }

    @Test
    @DisplayName("멈춘 알림을 다시 보내도 수와 가장 이른 전이 시각이 그대로다")
    fun keepStalledAfterResend() = runBlocking {
        val stalled = requested("request-1", NOW.minusSeconds(900))
        notificationPersistenceAdapter.save(stalled.resend(NOW, "customer request").original)

        assertEquals(1, adapter.countByStatus(NotificationStatus.REQUESTED))
        assertEquals(NOW.minusSeconds(900), adapter.findOldestTransitionAt(NotificationStatus.REQUESTED))
    }

    @Test
    @DisplayName("다시 보내지 않은 알림만 센다")
    fun countNotResent() = runBlocking {
        save("request-1", NOW)
        notificationPersistenceAdapter.save(requested("request-2", NOW).resend(NOW, "customer request").original)

        assertEquals(1, adapter.countNotResent(NotificationStatus.REQUESTED))
    }

    @Test
    @DisplayName("다시 보내지 않은 알림은 재발송 횟수가 든 index로 센다")
    fun useResendCountIndex() = runBlocking {
        save("request-1", NOW)
        repeat(3) {
            notificationPersistenceAdapter.save(requested("resent-$it", NOW).resend(NOW, "customer request").original)
        }
        val indexes = MongoIndexes(mongoTemplate)
        indexes.createDeclared(NotificationDocument::class)

        assertEquals(
            setOf("idx_notifications_status_resend_count_updated_at"),
            indexes.chosenFor(NotificationDocument::class, notResentQuery(NotificationStatus.REQUESTED)).toSet(),
        )
    }

    @Test
    @DisplayName("상태와 전이 시각 index로 정렬 없이 찾는다")
    fun useStatusTransitionAtIndex() = runBlocking {
        save("request-1", NOW)
        val indexes = MongoIndexes(mongoTemplate)
        indexes.createDeclared(NotificationDocument::class)

        val query = oldestTransitionQuery(NotificationStatus.REQUESTED)

        assertEquals(
            setOf("idx_notifications_stalled"),
            indexes.chosenFor(NotificationDocument::class, query).toSet(),
        )
        assertFalse("SORT" in indexes.stagesFor(NotificationDocument::class, query))
    }

    private suspend fun save(requestId: String, now: Instant) {
        notificationPersistenceAdapter.save(requested(requestId, now))
    }

    private fun requested(requestId: String, now: Instant): Notification {
        return Notification.request(
            requestId = requestId,
            requester = "notification-routing",
            channel = NotificationChannel.SLACK,
            recipientId = "user-1",
            message = "hello",
            origin = NotificationOrigin.NONE,
            now = now,
        )
    }
}
