package me.rgunny.kachi.notification.service.adapter.outbound.persistence.outbox

import java.time.Instant
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlinx.coroutines.runBlocking
import me.rgunny.kachi.notification.application.port.outbound.outbox.model.NotificationOutboxSearchCursor
import me.rgunny.kachi.notification.application.port.outbound.outbox.model.NotificationOutboxSearchFilter
import me.rgunny.kachi.notification.domain.NotificationOutboxId
import me.rgunny.kachi.notification.domain.NotificationOutboxStatus
import me.rgunny.kachi.notification.service.adapter.outbound.persistence.PersistenceAdapterIntegrationTest
import me.rgunny.kachi.notification.service.fixture.NotificationServiceTestFixture.NOW
import me.rgunny.kachi.notification.service.fixture.NotificationServiceTestFixture.outbox
import me.rgunny.kachi.notification.service.support.MongoIndexes
import me.rgunny.kachi.notification.service.support.putOutbox
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.data.mongodb.core.ReactiveMongoTemplate
import org.springframework.data.mongodb.core.query.Query

@DisplayName("NotificationMongoOutboxSearchPersistenceAdapter 통합 테스트")
class NotificationMongoOutboxSearchPersistenceAdapterIntegrationTest : PersistenceAdapterIntegrationTest() {

    @Autowired
    private lateinit var adapter: NotificationMongoOutboxSearchPersistenceAdapter

    @Autowired
    private lateinit var mongoTemplate: ReactiveMongoTemplate

    @BeforeEach
    fun cleanUp() {
        mongoTemplate.remove(Query(), NotificationOutboxDocument::class.java).block()
        MongoIndexes(mongoTemplate).createDeclared(NotificationOutboxDocument::class)
    }

    @Test
    @DisplayName("상태와 기간에 드는 outbox만 최근에 만든 순으로 찾는다")
    fun searchByStatusAndPeriod() = runBlocking {
        val old = save(NOW, NotificationOutboxStatus.PENDING)
        val recent = save(NOW.plusSeconds(60), NotificationOutboxStatus.PENDING)
        save(NOW, NotificationOutboxStatus.PUBLISHED)
        save(FROM.minusMillis(1), NotificationOutboxStatus.PENDING)

        assertEquals(listOf(recent, old), search(filter(NotificationOutboxStatus.PENDING)))
    }

    @Test
    @DisplayName("outbox 목록의 기간은 시작을 포함하고 끝을 포함하지 않는다")
    fun searchByPeriod() = runBlocking {
        val first = save(FROM)
        val last = save(UNTIL.minusMillis(1))
        save(FROM.minusMillis(1))
        save(UNTIL)

        assertEquals(listOf(last, first), search(filter()))
    }

    @Test
    @DisplayName("상태를 고르지 않으면 기간 안의 모든 outbox를 찾는다")
    fun searchWithoutStatus() = runBlocking {
        val saved = NotificationOutboxStatus.entries.map { save(NOW, it) }

        assertEquals(saved.toSet(), search(filter()).toSet())
    }

    @Test
    @DisplayName("만든 시각이 같은 outbox도 빠뜨리거나 겹치지 않고 이어 찾는다")
    fun searchNextPage() = runBlocking {
        val sameTime = List(5) { save(NOW) }
        val older = save(NOW.minusSeconds(1), NotificationOutboxStatus.PUBLISHED)

        val pages = readPages(size = 2)

        assertEquals(listOf(2, 2, 2), pages.map { it.size })
        assertEquals(sameTime.sortedByDescending { it.id.toString() } + older, pages.flatten())
    }

    @Test
    @DisplayName("outbox의 첫 페이지와 다음 페이지를 index로 찾고 읽은 뒤 정렬하지 않는다")
    fun useIndex() = runBlocking {
        repeat(60) { save(NOW.minusSeconds(it.toLong()), NotificationOutboxStatus.entries[it % NotificationOutboxStatus.entries.size]) }
        val indexes = MongoIndexes(mongoTemplate)
        val filters = listOf(
            filter(),
            filter(NotificationOutboxStatus.PENDING),
            filter(NotificationOutboxStatus.PENDING, NotificationOutboxStatus.PUBLISHED),
        )

        for (filter in filters) {
            for (cursor in listOf(null, NotificationOutboxSearchCursor(NOW.minusSeconds(30), NotificationOutboxId.newId()))) {
                val query = outboxSearchQuery(filter, cursor, size = 20)

                assertEquals(setOf("idx_notification_outboxes_status_created_at_id"), indexes.chosenFor(NotificationOutboxDocument::class, query).toSet())
                assertFalse("SORT" in indexes.stagesFor(NotificationOutboxDocument::class, query))
            }
        }
    }

    private suspend fun search(filter: NotificationOutboxSearchFilter): List<NotificationOutboxId> {
        return adapter.search(filter, after = null, size = 20).map { it.id }
    }

    private suspend fun readPages(size: Int): List<List<NotificationOutboxId>> {
        val pages = mutableListOf<List<NotificationOutboxId>>()
        var cursor: NotificationOutboxSearchCursor? = null
        while (true) {
            val page = adapter.search(filter(), cursor, size)
            if (page.isEmpty()) return pages
            pages += page.map { it.id }
            cursor = page.last().let { NotificationOutboxSearchCursor(it.createdAt, it.id) }
        }
    }

    private suspend fun save(
        createdAt: Instant,
        status: NotificationOutboxStatus = NotificationOutboxStatus.PENDING,
    ): NotificationOutboxId {
        val outbox = outbox(createdAt, status)
        mongoTemplate.putOutbox(outbox)
        return outbox.id
    }

    private fun filter(vararg statuses: NotificationOutboxStatus): NotificationOutboxSearchFilter {
        return NotificationOutboxSearchFilter(statuses.toSet(), from = FROM, until = UNTIL)
    }

    private companion object {
        val FROM: Instant = NOW.minusSeconds(3600)
        val UNTIL: Instant = NOW.plusSeconds(3600)
    }
}
