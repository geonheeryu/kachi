package me.rgunny.kachi.notification.service.adapter.outbound.persistence.notification

import java.time.Instant
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlinx.coroutines.runBlocking
import me.rgunny.kachi.notification.application.port.outbound.notification.model.NotificationSearchCursor
import me.rgunny.kachi.notification.application.port.outbound.notification.model.NotificationSearchFilter
import me.rgunny.kachi.notification.domain.Notification
import me.rgunny.kachi.notification.domain.NotificationChannel
import me.rgunny.kachi.notification.domain.NotificationId
import me.rgunny.kachi.notification.domain.NotificationOrigin
import me.rgunny.kachi.notification.domain.NotificationStatus
import me.rgunny.kachi.notification.service.adapter.outbound.persistence.PersistenceAdapterIntegrationTest
import me.rgunny.kachi.notification.service.fixture.NotificationServiceTestFixture.NOW
import me.rgunny.kachi.notification.service.support.MongoIndexes
import org.bson.Document
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.data.domain.Sort
import org.springframework.data.mongodb.core.ReactiveMongoTemplate
import org.springframework.data.mongodb.core.query.Criteria
import org.springframework.data.mongodb.core.query.Query

@DisplayName("NotificationMongoSearchPersistenceAdapter 통합 테스트")
class NotificationMongoSearchPersistenceAdapterIntegrationTest : PersistenceAdapterIntegrationTest() {

    @Autowired
    private lateinit var adapter: NotificationMongoSearchPersistenceAdapter

    @Autowired
    private lateinit var notificationPersistenceAdapter: NotificationMongoPersistenceAdapter

    @Autowired
    private lateinit var mongoTemplate: ReactiveMongoTemplate

    @BeforeEach
    fun cleanUp() {
        mongoTemplate.remove(Query(), NotificationHistoryDocument::class.java).block()
        mongoTemplate.remove(Query(), NotificationDocument::class.java).block()
        MongoIndexes(mongoTemplate).createDeclared(NotificationDocument::class)
    }

    @Test
    @DisplayName("상태, 채널, 수신자, 기간에 모두 드는 알림만 최근에 접수한 순으로 찾는다")
    fun searchByAllConditions() = runBlocking {
        val old = save(dead("old", NOW))
        val recent = save(dead("recent", NOW.plusSeconds(60)))
        save(sent("other-status", NOW))
        save(dead("other-channel", NOW, channel = NotificationChannel.TELEGRAM))
        save(dead("other-recipient", NOW, recipientId = "user-2"))
        save(dead("before-period", FROM.minusMillis(1)))
        val filter = filter(
            statuses = setOf(NotificationStatus.DEAD, NotificationStatus.OUTCOME_UNKNOWN),
            channel = NotificationChannel.SLACK,
            recipientId = "user-1",
        )

        assertEquals(listOf(recent.id, old.id), search(filter))
    }

    @Test
    @DisplayName("기간의 시작은 포함하고 끝은 포함하지 않는다")
    fun searchByPeriod() = runBlocking {
        val first = save(dead("first", FROM))
        val last = save(dead("last", UNTIL.minusMillis(1)))
        save(dead("before", FROM.minusMillis(1)))
        save(dead("after", UNTIL))

        assertEquals(listOf(last.id, first.id), search(filter()))
    }

    @Test
    @DisplayName("조건을 고르지 않으면 기간 안의 모든 알림을 찾는다")
    fun searchWithoutConditions() = runBlocking {
        val saved = listOf(
            save(requested("requested", NOW)),
            save(sent("sent", NOW, channel = NotificationChannel.TELEGRAM)),
            save(dead("dead", NOW, recipientId = "user-2")),
            save(resent(dead("resent", NOW))),
        )

        assertEquals(saved.map { it.id }.toSet(), search(filter()).toSet())
    }

    @Test
    @DisplayName("다시 보낸 알림을 빼고 찾는다")
    fun excludeResent() = runBlocking {
        val notResent = save(dead("not-resent", NOW))
        save(resent(dead("resent", NOW)))

        assertEquals(listOf(notResent.id), search(filter(excludeResent = true)))
    }

    @Test
    @DisplayName("사유에 든 글자로 찾고 정규식 기호를 글자로 읽는다")
    fun searchByReason() = runBlocking {
        val matched = save(dead("matched", NOW, reason = "slack webhook permanent error. status=404 (gone)"))
        save(dead("regex-only", NOW, reason = "slack webhook permanent errorX status=404 gone"))

        assertEquals(listOf(matched.id), search(filter(failureReason = "error. status=404 (gone)")))
    }

    @Test
    @DisplayName("사유 검색은 대소문자를 구분한다")
    fun searchByReasonWithCase() = runBlocking {
        save(dead("lower-case", NOW, reason = "slack webhook rate limited"))

        assertEquals(emptyList(), search(filter(failureReason = "Rate limited")))
    }

    @Test
    @DisplayName("상태를 고르지 않고 사유로 찾으면 발송된 알림은 읽지 않는다")
    fun skipSentWhenSearchingByReason() {
        val statuses = searchQuery(filter(failureReason = "rate limited"), after = null, size = 20)
            .queryObject.get("status", Document::class.java)
            .getList("\$in", String::class.java)

        assertEquals(NotificationStatus.entries.map { it.name }.toSet() - "SENT", statuses.toSet())
    }

    @Test
    @DisplayName("발송된 알림만 골라 사유로 찾으면 빈 목록을 돌려준다")
    fun searchSentByReason() = runBlocking {
        save(sent("sent", NOW))

        assertEquals(emptyList(), search(filter(statuses = setOf(NotificationStatus.SENT), failureReason = "rate limited")))
    }

    @Test
    @DisplayName("접수 시각이 같은 알림도 빠뜨리거나 겹치지 않고 이어 찾는다")
    fun searchNextPage() = runBlocking {
        val sameTime = List(5) { save(dead("same-time-$it", NOW)) }
        val older = save(sent("older", NOW.minusSeconds(1)))

        val pages = readPages(size = 2)

        assertEquals(listOf(2, 2, 2), pages.map { it.size })
        assertEquals(sameTime.map { it.id }.toSet() + older.id, pages.flatten().toSet())
        assertEquals(older.id, pages.flatten().last())
    }

    @Test
    @DisplayName("상태와 채널을 고르든 고르지 않든 첫 페이지와 다음 페이지를 index로 찾고 읽은 뒤 정렬하지 않는다")
    fun useIndex() = runBlocking {
        saveMixed(count = 60)
        val indexes = MongoIndexes(mongoTemplate)
        val filters = listOf(
            filter(),
            filter(statuses = setOf(NotificationStatus.DEAD)),
            filter(statuses = setOf(NotificationStatus.RETRY_WAIT)),
            filter(channel = NotificationChannel.TELEGRAM),
            filter(statuses = setOf(NotificationStatus.DEAD), channel = NotificationChannel.EMAIL),
        )

        for (filter in filters) {
            for (cursor in listOf(null, NotificationSearchCursor(NOW, NotificationId.newId()))) {
                val query = searchQuery(filter, cursor, size = 20)

                assertEquals(setOf(INDEX_STATUS_CHANNEL), indexes.chosenFor(NotificationDocument::class, query).toSet())
                assertFalse("SORT" in indexes.stagesFor(NotificationDocument::class, query))
            }
        }
    }

    @Test
    @DisplayName("맞는 사유가 없는 검색 뒤에도 첫 페이지와 다음 페이지를 순서대로 읽는 index로 찾는다")
    fun keepIndexAfterEmptySearch() = runBlocking {
        saveMixed(count = 60)

        for (cursor in listOf(null, NotificationSearchCursor(NOW, NotificationId.newId()))) {
            repeat(5) { search(filter(failureReason = "no such reason"), cursor) }

            val executed = profiled { search(filter(failureReason = "rate limited"), cursor) }

            assertFalse(executed.getBoolean("hasSortStage", false))
            assertEquals(setOf("IXSCAN { status: 1, channel: 1, requestedAt: -1, _id: -1 }"), scansOf(executed))
        }
    }

    @Test
    @DisplayName("첫 페이지와 다음 페이지 모두 MongoDB가 고를 계획이 하나다")
    fun haveSinglePlan() = runBlocking {
        saveMixed(count = 60)
        val indexes = MongoIndexes(mongoTemplate)

        for (filter in listOf(filter(failureReason = "rate limited"), filter(recipientId = "user-1"))) {
            for (cursor in listOf(null, NotificationSearchCursor(NOW, NotificationId.newId()))) {
                assertEquals(1, indexes.planCountFor(NotificationDocument::class, searchQuery(filter, cursor, size = 20)))
            }
        }
    }

    @Test
    @DisplayName("수신자로 찾으면 수신자의 index를 쓴다")
    fun useRecipientIndex() = runBlocking {
        saveMixed(count = 60)
        val indexes = MongoIndexes(mongoTemplate)

        for (cursor in listOf(null, NotificationSearchCursor(NOW, NotificationId.newId()))) {
            val query = searchQuery(filter(recipientId = "user-1"), cursor, size = 20)

            assertEquals(setOf(INDEX_RECEIVED), indexes.chosenFor(NotificationDocument::class, query).toSet())
            assertFalse("SORT" in indexes.stagesFor(NotificationDocument::class, query))
        }
    }

    private suspend fun search(
        filter: NotificationSearchFilter,
        after: NotificationSearchCursor? = null,
    ): List<NotificationId> {
        return adapter.search(filter, after, size = 20).map { it.id }
    }

    private suspend fun readPages(size: Int): List<List<NotificationId>> {
        val pages = mutableListOf<List<NotificationId>>()
        var cursor: NotificationSearchCursor? = null
        while (true) {
            val page = adapter.search(filter(), cursor, size)
            if (page.isEmpty()) return pages
            pages += page.map { it.id }
            cursor = page.last().let { NotificationSearchCursor(it.requestedAt, it.id) }
        }
    }

    /**
     * [work]가 부른 알림 조회를 MongoDB가 실제로 실행한 기록을 돌려주는 함수.
     *
     * explain은 앞선 조회가 남긴 계획을 쓰지 않는다.
     */
    private suspend fun profiled(work: suspend () -> Unit): Document {
        mongoTemplate.executeCommand(Document("profile", 2)).block()
        try {
            work()
        } finally {
            mongoTemplate.executeCommand(Document("profile", 0)).block()
        }
        val query = Query.query(Criteria.where("op").`is`("query").and("command.find").`is`("notifications"))
            .with(Sort.by(Sort.Direction.DESC, "ts"))
            .limit(1)
        return checkNotNull(mongoTemplate.findOne(query, Document::class.java, "system.profile").block())
    }

    private fun scansOf(executed: Document): Set<String> {
        return Regex("IXSCAN \\{[^}]*}").findAll(executed.getString("planSummary")).map { it.value }.toSet()
    }

    private suspend fun saveMixed(count: Int) {
        val channels = listOf(NotificationChannel.SLACK, NotificationChannel.TELEGRAM)
        repeat(count) {
            val requestedAt = NOW.minusSeconds(it.toLong())
            val channel = channels[it % channels.size]
            save(if (it % 3 == 0) sent("mixed-$it", requestedAt, channel) else dead("mixed-$it", requestedAt, channel))
        }
    }

    private suspend fun save(notification: Notification): Notification = notificationPersistenceAdapter.save(notification)

    private fun filter(
        statuses: Set<NotificationStatus> = emptySet(),
        channel: NotificationChannel? = null,
        recipientId: String? = null,
        failureReason: String? = null,
        excludeResent: Boolean = false,
    ): NotificationSearchFilter {
        return NotificationSearchFilter(statuses, channel, recipientId, failureReason, excludeResent, from = FROM, until = UNTIL)
    }

    private fun resent(notification: Notification): Notification = notification.resend(NOW, "customer request").original

    private fun sent(
        requestId: String,
        requestedAt: Instant,
        channel: NotificationChannel = NotificationChannel.SLACK,
    ): Notification {
        return requested(requestId, requestedAt, channel)
            .markProcessing(requestedAt.plusSeconds(1), "worker-1")
            .markSent(requestedAt.plusSeconds(2))
    }

    private fun dead(
        requestId: String,
        requestedAt: Instant,
        channel: NotificationChannel = NotificationChannel.SLACK,
        recipientId: String = "user-1",
        reason: String = "slack webhook rate limited",
    ): Notification {
        return requested(requestId, requestedAt, channel, recipientId)
            .markProcessing(requestedAt.plusSeconds(1), "worker-1")
            .markFailed(requestedAt.plusSeconds(2), reason)
            .markDead(requestedAt.plusSeconds(2), reason)
    }

    private fun requested(
        requestId: String,
        requestedAt: Instant,
        channel: NotificationChannel = NotificationChannel.SLACK,
        recipientId: String = "user-1",
    ): Notification {
        return Notification.request(
            requestId = requestId,
            requester = "notification-routing",
            channel = channel,
            recipientId = recipientId,
            message = "요약",
            origin = NotificationOrigin.NONE,
            now = requestedAt,
        )
    }

    private companion object {
        val FROM: Instant = NOW.minusSeconds(3600)
        val UNTIL: Instant = NOW.plusSeconds(3600)
    }
}
