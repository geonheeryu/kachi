package me.rgunny.kachi.notification.service.adapter.outbound.persistence.operation

import java.time.Instant
import java.util.UUID
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlinx.coroutines.runBlocking
import me.rgunny.kachi.notification.application.port.outbound.operation.model.NotificationOperationCursor
import me.rgunny.kachi.notification.application.port.outbound.operation.model.NotificationOperationFilter
import me.rgunny.kachi.notification.domain.NotificationId
import me.rgunny.kachi.notification.domain.NotificationOperation
import me.rgunny.kachi.notification.domain.NotificationOperationId
import me.rgunny.kachi.notification.domain.NotificationOperationType
import me.rgunny.kachi.notification.service.adapter.outbound.persistence.PersistenceAdapterIntegrationTest
import me.rgunny.kachi.notification.service.fixture.NotificationServiceTestFixture.ADMIN_ID
import me.rgunny.kachi.notification.service.fixture.NotificationServiceTestFixture.NOW
import me.rgunny.kachi.notification.service.support.MongoIndexes
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.data.mongodb.core.ReactiveMongoTemplate
import org.springframework.data.mongodb.core.query.Query

@DisplayName("NotificationMongoOperationPersistenceAdapter 통합 테스트")
class NotificationMongoOperationPersistenceAdapterIntegrationTest : PersistenceAdapterIntegrationTest() {

    @Autowired
    private lateinit var adapter: NotificationMongoOperationPersistenceAdapter

    @Autowired
    private lateinit var mapper: NotificationOperationDocumentMapper

    @Autowired
    private lateinit var mongoTemplate: ReactiveMongoTemplate

    @BeforeEach
    fun cleanUp() {
        mongoTemplate.remove(Query(), NotificationOperationDocument::class.java).block()
    }

    @Test
    @DisplayName("기록의 모든 값을 저장한 그대로 읽는다")
    fun readStoredValues() = runBlocking {
        val stored = save(type = NotificationOperationType.RESEND, createdNotificationId = NotificationId.newId())

        val found = adapter.find(filter(), after = null, size = 10).single()

        assertEquals(mapper.toDocument(stored), mapper.toDocument(found))
    }

    @Test
    @DisplayName("종류와 기간에 드는 기록만 최근 순으로 읽고 기간의 끝은 포함하지 않는다")
    fun findByTypeAndPeriod() = runBlocking {
        val first = save(operatedAt = FROM)
        val last = save(operatedAt = UNTIL.minusMillis(1))
        save(operatedAt = FROM.minusMillis(1))
        save(operatedAt = UNTIL)
        save(type = NotificationOperationType.OUTBOX_RECOVERY)

        val found = adapter.find(filter(NotificationOperationType.DLT_DISCARD), after = null, size = 10)

        assertEquals(listOf(last.id, first.id), found.map { it.id })
    }

    @Test
    @DisplayName("같은 시각의 기록도 빠뜨리거나 겹치지 않고 이어 읽는다")
    fun findNextPage() = runBlocking {
        val sameTime = List(5) { save() }
        val older = save(operatedAt = NOW.minusSeconds(1))

        val pages = readPages(size = 2)

        assertEquals(listOf(2, 2, 2), pages.map { it.size })
        assertEquals(sameTime.map { it.id }.toSet() + older.id, pages.flatten().toSet())
        assertEquals(older.id, pages.flatten().last())
    }

    @Test
    @DisplayName("종류를 거르든 거르지 않든 첫 페이지와 다음 페이지를 index로 찾고 읽은 뒤 정렬하지 않는다")
    fun useIndex() = runBlocking {
        val indexes = MongoIndexes(mongoTemplate)
        indexes.createDeclared(NotificationOperationDocument::class)
        val indexByType = mapOf(
            null to "idx_notification_operations_operated_at",
            NotificationOperationType.RESEND to "idx_notification_operations_type_operated_at",
        )

        for ((type, index) in indexByType) {
            for (cursor in listOf(null, NotificationOperationCursor(NOW, NotificationOperationId.newId()))) {
                val query = operationQuery(filter(type), cursor, size = 20)

                assertEquals(setOf(index), indexes.chosenFor(NotificationOperationDocument::class, query).toSet())
                assertFalse("SORT" in indexes.stagesFor(NotificationOperationDocument::class, query))
            }
        }
    }

    private suspend fun readPages(size: Int): List<List<NotificationOperationId>> {
        val pages = mutableListOf<List<NotificationOperationId>>()
        var cursor: NotificationOperationCursor? = null
        while (true) {
            val page = adapter.find(filter(), cursor, size)
            if (page.isEmpty()) return pages
            pages += page.map { it.id }
            cursor = page.last().let { NotificationOperationCursor(it.operatedAt, it.id) }
        }
    }

    private fun filter(type: NotificationOperationType? = null): NotificationOperationFilter {
        return NotificationOperationFilter(type = type, from = FROM, until = UNTIL)
    }

    private fun save(
        type: NotificationOperationType = NotificationOperationType.DLT_DISCARD,
        createdNotificationId: NotificationId? = null,
        operatedAt: Instant = NOW,
    ): NotificationOperation {
        val operation = NotificationOperation.restore(
            id = NotificationOperationId.newId(),
            type = type,
            targetId = UUID.randomUUID(),
            adminId = ADMIN_ID,
            reason = "customer request",
            fromStatus = "PENDING",
            toStatus = "DISCARDED",
            createdNotificationId = createdNotificationId,
            operatedAt = operatedAt,
        )
        mongoTemplate.insert(mapper.toDocument(operation)).block()

        return operation
    }

    private companion object {
        val FROM: Instant = NOW.minusSeconds(3600)
        val UNTIL: Instant = NOW.plusSeconds(3600)
    }
}
