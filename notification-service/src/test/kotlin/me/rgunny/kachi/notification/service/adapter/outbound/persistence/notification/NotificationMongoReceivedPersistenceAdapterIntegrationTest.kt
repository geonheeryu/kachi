package me.rgunny.kachi.notification.service.adapter.outbound.persistence.notification

import java.time.Instant
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlinx.coroutines.runBlocking
import me.rgunny.kachi.notification.application.port.outbound.notification.model.ReceivedNotificationCursor
import me.rgunny.kachi.notification.domain.Notification
import me.rgunny.kachi.notification.domain.NotificationChannel
import me.rgunny.kachi.notification.domain.NotificationId
import me.rgunny.kachi.notification.domain.NotificationOrigin
import me.rgunny.kachi.notification.service.adapter.outbound.persistence.PersistenceAdapterIntegrationTest
import me.rgunny.kachi.notification.service.adapter.outbound.persistence.notification.NotificationMongoReceivedPersistenceAdapter.Companion.receivedQuery
import me.rgunny.kachi.notification.service.fixture.NotificationServiceTestFixture.NOW
import me.rgunny.kachi.notification.service.support.MongoIndexes
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.data.mongodb.core.ReactiveMongoTemplate
import org.springframework.data.mongodb.core.query.Query

@DisplayName("NotificationMongoReceivedPersistenceAdapter 통합 테스트")
class NotificationMongoReceivedPersistenceAdapterIntegrationTest : PersistenceAdapterIntegrationTest() {

    @Autowired
    private lateinit var adapter: NotificationMongoReceivedPersistenceAdapter

    @Autowired
    private lateinit var notificationPersistenceAdapter: NotificationMongoPersistenceAdapter

    @Autowired
    private lateinit var mongoTemplate: ReactiveMongoTemplate

    @BeforeEach
    fun cleanUp() {
        mongoTemplate.remove(Query(), NotificationHistoryDocument::class.java).block()
        mongoTemplate.remove(Query(), NotificationDocument::class.java).block()
    }

    @Test
    @DisplayName("내가 받은 알림만 최근에 접수한 순으로 조회한다")
    fun findReceivedOnly() = runBlocking {
        val old = save(sent("old", NOW))
        val recent = save(sent("recent", NOW.plusSeconds(60)))
        save(sent("other-user", NOW, recipientId = "user-2"))
        save(requested("not-sent", NOW, "user-1"))

        val result = adapter.findReceived("user-1", after = null, size = 10)

        assertEquals(listOf(recent.id, old.id), result.map { it.id })
    }

    @Test
    @DisplayName("접수 시각이 같아도 빠지거나 겹치지 않게 이어서 읽는다")
    fun findNextPage() = runBlocking {
        val saved = (1..5).map { save(sent("same-time-$it", NOW)) } + save(sent("older", NOW.minusSeconds(1)))

        val pages = readPages(size = 2)

        assertEquals(listOf(2, 2, 2), pages.map { it.size })
        assertEquals(saved.map { it.id }.toSet(), pages.flatten().toSet())
        assertEquals(saved.last().id, pages.flatten().last())
    }

    @Test
    @DisplayName("첫 페이지와 다음 페이지 모두 index로 정렬 없이 찾는다")
    fun useIndex() = runBlocking {
        val indexes = MongoIndexes(mongoTemplate)
        indexes.createDeclared(NotificationDocument::class)

        for (cursor in listOf(null, ReceivedNotificationCursor(NOW, NotificationId.newId()))) {
            val query = receivedQuery("user-1", cursor, size = 20)

            assertEquals(setOf("idx_notifications_received"), indexes.chosenFor(NotificationDocument::class, query).toSet())
            assertFalse("SORT" in indexes.stagesFor(NotificationDocument::class, query))
        }
    }

    private suspend fun readPages(size: Int): List<List<NotificationId>> {
        val pages = mutableListOf<List<NotificationId>>()
        var cursor: ReceivedNotificationCursor? = null
        while (true) {
            val page = adapter.findReceived("user-1", cursor, size)
            if (page.isEmpty()) return pages
            pages += page.map { it.id }
            cursor = page.last().let { ReceivedNotificationCursor(it.requestedAt, it.id) }
        }
    }

    private suspend fun save(notification: Notification): Notification = notificationPersistenceAdapter.save(notification)

    private fun sent(requestId: String, requestedAt: Instant, recipientId: String = "user-1"): Notification {
        return requested(requestId, requestedAt, recipientId)
            .markProcessing(requestedAt.plusSeconds(1), "worker-1")
            .markSent(requestedAt.plusSeconds(2))
    }

    private fun requested(requestId: String, requestedAt: Instant, recipientId: String): Notification {
        return Notification.request(
            requestId = requestId,
            requester = "notification-routing",
            channel = NotificationChannel.SLACK,
            recipientId = recipientId,
            message = "요약",
            origin = NotificationOrigin.NONE,
            now = requestedAt
        )
    }
}
