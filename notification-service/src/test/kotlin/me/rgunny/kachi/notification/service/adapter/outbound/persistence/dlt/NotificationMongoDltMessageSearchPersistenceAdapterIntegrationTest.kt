package me.rgunny.kachi.notification.service.adapter.outbound.persistence.dlt

import java.time.Instant
import java.util.UUID
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlinx.coroutines.runBlocking
import me.rgunny.kachi.notification.application.port.outbound.dlt.model.NotificationDltMessageSearchCursor
import me.rgunny.kachi.notification.application.port.outbound.dlt.model.NotificationDltMessageSearchFilter
import me.rgunny.kachi.notification.domain.NotificationDltMessageId
import me.rgunny.kachi.notification.domain.NotificationDltMessageStatus
import me.rgunny.kachi.notification.service.adapter.outbound.persistence.PersistenceAdapterIntegrationTest
import me.rgunny.kachi.notification.service.fixture.NotificationServiceTestFixture.NOW
import me.rgunny.kachi.notification.service.fixture.NotificationServiceTestFixture.dltMessageDocument
import me.rgunny.kachi.notification.service.support.MongoIndexes
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.data.mongodb.core.ReactiveMongoTemplate
import org.springframework.data.mongodb.core.query.Query

@DisplayName("NotificationMongoDltMessageSearchPersistenceAdapter 통합 테스트")
class NotificationMongoDltMessageSearchPersistenceAdapterIntegrationTest : PersistenceAdapterIntegrationTest() {

    @Autowired
    private lateinit var adapter: NotificationMongoDltMessageSearchPersistenceAdapter

    @Autowired
    private lateinit var mongoTemplate: ReactiveMongoTemplate

    private var nextOffset = 0L

    @BeforeEach
    fun cleanUp() {
        mongoTemplate.remove(Query(), NotificationDltMessageDocument::class.java).block()
        MongoIndexes(mongoTemplate).createDeclared(NotificationDltMessageDocument::class)
    }

    @Test
    @DisplayName("상태와 기간에 드는 DLT 메시지만 최근에 들어온 순으로 찾는다")
    fun searchByStatusAndPeriod() = runBlocking {
        val old = save(NOW, NotificationDltMessageStatus.PENDING)
        val recent = save(NOW.plusSeconds(60), NotificationDltMessageStatus.PENDING)
        save(NOW, NotificationDltMessageStatus.DISCARDED)
        save(FROM.minusMillis(1), NotificationDltMessageStatus.PENDING)

        assertEquals(listOf(recent, old), search(filter(NotificationDltMessageStatus.PENDING)))
    }

    @Test
    @DisplayName("DLT 목록의 기간은 시작을 포함하고 끝을 포함하지 않는다")
    fun searchByPeriod() = runBlocking {
        val first = save(FROM)
        val last = save(UNTIL.minusMillis(1))
        save(FROM.minusMillis(1))
        save(UNTIL)

        assertEquals(listOf(last, first), search(filter()))
    }

    @Test
    @DisplayName("상태를 고르지 않으면 기간 안의 모든 DLT 메시지를 찾는다")
    fun searchWithoutStatus() = runBlocking {
        val saved = NotificationDltMessageStatus.entries.map { save(NOW, it) }

        assertEquals(saved.toSet(), search(filter()).toSet())
    }

    @Test
    @DisplayName("들어온 시각이 같은 DLT 메시지도 빠뜨리거나 겹치지 않고 이어 찾는다")
    fun searchNextPage() = runBlocking {
        val sameTime = List(5) { save(NOW) }
        val older = save(NOW.minusSeconds(1), NotificationDltMessageStatus.DISCARDED)

        val pages = readPages(size = 2)

        assertEquals(listOf(2, 2, 2), pages.map { it.size })
        assertEquals(sameTime.sortedByDescending { it.id.toString() } + older, pages.flatten())
    }

    @Test
    @DisplayName("DLT의 첫 페이지와 다음 페이지를 index로 찾고 읽은 뒤 정렬하지 않는다")
    fun useIndex() = runBlocking {
        repeat(60) { save(NOW.minusSeconds(it.toLong()), NotificationDltMessageStatus.entries[it % NotificationDltMessageStatus.entries.size]) }
        val indexes = MongoIndexes(mongoTemplate)
        val filters = listOf(
            filter(),
            filter(NotificationDltMessageStatus.PENDING),
            filter(NotificationDltMessageStatus.PENDING, NotificationDltMessageStatus.DISCARDED),
        )

        for (filter in filters) {
            for (cursor in listOf(null, NotificationDltMessageSearchCursor(NOW.minusSeconds(30), NotificationDltMessageId.of(UUID.randomUUID())))) {
                val query = dltMessageSearchQuery(filter, cursor, size = 20)

                assertEquals(setOf("idx_notification_dlt_status_dead_lettered_at_id"), indexes.chosenFor(NotificationDltMessageDocument::class, query).toSet())
                assertFalse("SORT" in indexes.stagesFor(NotificationDltMessageDocument::class, query))
            }
        }
    }

    private suspend fun search(filter: NotificationDltMessageSearchFilter): List<NotificationDltMessageId> {
        return adapter.search(filter, after = null, size = 20).map { it.id }
    }

    private suspend fun readPages(size: Int): List<List<NotificationDltMessageId>> {
        val pages = mutableListOf<List<NotificationDltMessageId>>()
        var cursor: NotificationDltMessageSearchCursor? = null
        while (true) {
            val page = adapter.search(filter(), cursor, size)
            if (page.isEmpty()) return pages
            pages += page.map { it.id }
            cursor = page.last().let { NotificationDltMessageSearchCursor(it.deadLetteredAt, it.id) }
        }
    }

    private fun save(
        deadLetteredAt: Instant,
        status: NotificationDltMessageStatus = NotificationDltMessageStatus.PENDING,
    ): NotificationDltMessageId {
        val document = dltMessageDocument(originalOffset = nextOffset++, deadLetteredAt = deadLetteredAt, status = status)
        mongoTemplate.insert(document).block()
        return NotificationDltMessageId.of(UUID.fromString(document.id))
    }

    private fun filter(vararg statuses: NotificationDltMessageStatus): NotificationDltMessageSearchFilter {
        return NotificationDltMessageSearchFilter(statuses.toSet(), from = FROM, until = UNTIL)
    }

    private companion object {
        val FROM: Instant = NOW.minusSeconds(3600)
        val UNTIL: Instant = NOW.plusSeconds(3600)
    }
}
