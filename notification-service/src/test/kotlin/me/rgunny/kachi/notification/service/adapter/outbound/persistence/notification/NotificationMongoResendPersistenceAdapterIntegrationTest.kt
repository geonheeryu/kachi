package me.rgunny.kachi.notification.service.adapter.outbound.persistence.notification

import java.time.Duration
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.launch
import kotlinx.coroutines.reactor.awaitSingle
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import me.rgunny.kachi.notification.domain.Notification
import me.rgunny.kachi.notification.domain.NotificationChannel
import me.rgunny.kachi.notification.domain.NotificationOperation
import me.rgunny.kachi.notification.domain.NotificationOrigin
import me.rgunny.kachi.notification.domain.NotificationOutbox
import me.rgunny.kachi.notification.domain.NotificationOutboxStatus
import me.rgunny.kachi.notification.domain.NotificationStatus
import me.rgunny.kachi.notification.domain.ResentNotification
import me.rgunny.kachi.notification.service.adapter.outbound.persistence.PersistenceAdapterIntegrationTest
import me.rgunny.kachi.notification.service.adapter.outbound.persistence.operation.NotificationOperationDocument
import me.rgunny.kachi.notification.service.adapter.outbound.persistence.operation.NotificationOperationDocumentMapper
import me.rgunny.kachi.notification.service.adapter.outbound.persistence.outbox.NotificationMongoOutboxPersistenceAdapter
import me.rgunny.kachi.notification.service.adapter.outbound.persistence.outbox.NotificationOutboxDocument
import me.rgunny.kachi.notification.service.adapter.outbound.persistence.outbox.NotificationOutboxDocumentMapper
import me.rgunny.kachi.notification.service.fixture.NotificationServiceTestFixture.ADMIN_ID
import me.rgunny.kachi.notification.service.fixture.NotificationServiceTestFixture.NOW
import me.rgunny.kachi.notification.service.support.MongoIndexes
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.data.mongodb.core.ReactiveMongoTemplate
import org.springframework.data.mongodb.core.query.Criteria
import org.springframework.data.mongodb.core.query.Query
import org.springframework.data.mongodb.core.query.Update
import org.springframework.transaction.reactive.TransactionalOperator
import org.springframework.transaction.reactive.executeAndAwait

@DisplayName("NotificationMongoResendPersistenceAdapter 통합 테스트")
class NotificationMongoResendPersistenceAdapterIntegrationTest : PersistenceAdapterIntegrationTest() {

    @Autowired
    private lateinit var adapter: NotificationMongoResendPersistenceAdapter

    @Autowired
    private lateinit var notificationPersistenceAdapter: NotificationMongoPersistenceAdapter

    @Autowired
    private lateinit var outboxPersistenceAdapter: NotificationMongoOutboxPersistenceAdapter

    @Autowired
    private lateinit var outboxMapper: NotificationOutboxDocumentMapper

    @Autowired
    private lateinit var operationMapper: NotificationOperationDocumentMapper

    @Autowired
    private lateinit var transactionalOperator: TransactionalOperator

    @Autowired
    private lateinit var mongoTemplate: ReactiveMongoTemplate

    @BeforeEach
    fun cleanUp() {
        mongoTemplate.remove(Query(), NotificationOutboxDocument::class.java).block()
        mongoTemplate.remove(Query(), NotificationHistoryDocument::class.java).block()
        mongoTemplate.remove(Query(), NotificationDocument::class.java).block()
        mongoTemplate.remove(Query(), NotificationOperationDocument::class.java).block()
        MongoIndexes(mongoTemplate).createDeclared(NotificationDocument::class)
    }

    @Test
    @DisplayName("새 알림과 outbox를 저장하고 원래 알림은 횟수와 변경 시각만 바꾼다")
    fun saveResent() = runBlocking {
        val original = notificationPersistenceAdapter.save(processingNotification())
        val resent = original.resend(NOW, "customer request")
        val outbox = outboxOf(resent.created)

        assertTrue(adapter.saveResent(resent, outbox, NotificationOperation.resend(resent, ADMIN_ID)))

        val created = assertNotNull(notificationPersistenceAdapter.findById(resent.created.id))
        assertEquals(NotificationStatus.REQUESTED, created.status)
        assertEquals(resent.created.resend, created.resend)
        assertEquals(NotificationOutboxStatus.PENDING, outboxPersistenceAdapter.findById(outbox.id)?.outboxStatus)

        val counted = assertNotNull(notificationPersistenceAdapter.findById(original.id))
        assertEquals(1, counted.resendCount)
        assertEquals(NOW, counted.updatedAt)
        assertEquals(NotificationStatus.PROCESSING, counted.status)
        assertEquals(original.claimedAt, counted.claimedAt)
        assertEquals(original.claimedBy, counted.claimedBy)
        assertEquals(original.lastTransitionAt, counted.lastTransitionAt)
    }

    @Test
    @DisplayName("저장된 횟수가 재발송 전 횟수와 다르면 새 알림도 outbox도 남기지 않는다")
    fun rejectWhenResendCountMoved() = runBlocking {
        val original = notificationPersistenceAdapter.save(processingNotification())
        val first = original.resend(NOW, "first")
        // 저장하지 않은 두 번째 재발송 위에서 만든 세 번째 재발송
        val stale = first.original.resend(NOW, "second").original.resend(NOW, "third")
        val outbox = outboxOf(stale.created)
        adapter.saveResent(first, outboxOf(first.created), NotificationOperation.resend(first, ADMIN_ID))

        assertFalse(adapter.saveResent(stale, outbox, NotificationOperation.resend(stale, ADMIN_ID)))

        assertNull(notificationPersistenceAdapter.findById(stale.created.id))
        assertNull(outboxPersistenceAdapter.findById(outbox.id))
        assertEquals(1, notificationPersistenceAdapter.findById(original.id)?.resendCount)
    }

    @Test
    @DisplayName("같은 횟수를 본 재발송이 함께 들어오면 하나만 저장한다")
    fun saveOnlyOneOfConcurrentResends() = runBlocking {
        val original = notificationPersistenceAdapter.save(processingNotification())

        val saved = List(CONCURRENT_RESENDS) {
            async(Dispatchers.IO) {
                val resent = original.resend(NOW, "customer request")
                adapter.saveResent(resent, outboxOf(resent.created), NotificationOperation.resend(resent, ADMIN_ID))
            }
        }.awaitAll()

        assertEquals(1, saved.count { it })
        assertEquals(1, notificationPersistenceAdapter.findById(original.id)?.resendCount)
        assertEquals(1, mongoTemplate.count(Query(), NotificationOutboxDocument::class.java).awaitSingle())
        assertEquals(2, mongoTemplate.count(Query(), NotificationDocument::class.java).awaitSingle())
        assertEquals(1, operationIds().size)
    }

    @Test
    @DisplayName("worker의 저장과 부딪히면 다시 저장하고 worker가 바꾼 상태를 덮지 않는다")
    fun retryWhenWorkerHoldsNotification() = runBlocking {
        val original = notificationPersistenceAdapter.save(processingNotification())
        val workerWrote = CompletableDeferred<Unit>()
        val retried = CompletableDeferred<Unit>()
        val worker = launch(Dispatchers.IO) {
            transactionalOperator.executeAndAwait {
                mongoTemplate.updateFirst(
                    Query.query(Criteria.where("_id").`is`(original.id.id.toString())),
                    Update().set("status", NotificationStatus.SENT.name).set("claimedAt", null).set("claimedBy", null),
                    NotificationDocument::class.java,
                ).awaitSingle()
                workerWrote.complete(Unit)
                retried.await()
            }
        }
        withTimeout(TIMEOUT.toMillis()) { workerWrote.await() }
        val resent = original.resend(NOW, "customer request")

        val saved = adapterSignallingRetry(retried).saveResent(resent, outboxOf(resent.created), NotificationOperation.resend(resent, ADMIN_ID))
        worker.join()

        assertTrue(saved)
        val counted = assertNotNull(notificationPersistenceAdapter.findById(original.id))
        assertEquals(NotificationStatus.SENT, counted.status)
        assertEquals(1, counted.resendCount)
    }

    @Test
    @DisplayName("outbox를 저장하지 못하면 새 알림도 원래 알림의 횟수도 남기지 않는다")
    fun rollbackWhenOutboxSaveFails() = runBlocking {
        val original = notificationPersistenceAdapter.save(processingNotification())
        val resent = original.resend(NOW, "customer request")
        val failingAdapter = adapterWith(outboxMapper = object : NotificationOutboxDocumentMapper() {
            override fun toDocument(outbox: NotificationOutbox): NotificationOutboxDocument {
                throw IllegalStateException("outbox save failure")
            }
        })

        assertFailsWith<IllegalStateException> {
            failingAdapter.saveResent(resent, outboxOf(resent.created), NotificationOperation.resend(resent, ADMIN_ID))
        }

        assertNull(notificationPersistenceAdapter.findById(resent.created.id))
        assertEquals(0, notificationPersistenceAdapter.findById(original.id)?.resendCount)
    }

    @Test
    @DisplayName("재발송과 그 기록을 함께 저장한다")
    fun saveResentWithOperation() = runBlocking {
        val original = notificationPersistenceAdapter.save(processingNotification())
        val resent = original.resend(NOW, "customer request")
        val operation = NotificationOperation.resend(resent, ADMIN_ID)

        assertTrue(adapter.saveResent(resent, outboxOf(resent.created), operation))

        assertNotNull(notificationPersistenceAdapter.findById(resent.created.id))
        assertEquals(1, notificationPersistenceAdapter.findById(original.id)?.resendCount)
        assertEquals(listOf(operation.id.id.toString()), operationIds())
    }

    @Test
    @DisplayName("재발송의 기록을 저장하지 못하면 재발송도 저장하지 않는다")
    fun rollbackWhenOperationSaveFails() = runBlocking {
        val original = notificationPersistenceAdapter.save(processingNotification())
        val resent = original.resend(NOW, "customer request")
        val failingAdapter = adapterWith(operationMapper = object : NotificationOperationDocumentMapper() {
            override fun toDocument(operation: NotificationOperation): NotificationOperationDocument {
                throw IllegalStateException("operation save failure")
            }
        })

        assertFailsWith<IllegalStateException> {
            failingAdapter.saveResent(resent, outboxOf(resent.created), NotificationOperation.resend(resent, ADMIN_ID))
        }

        assertNotResent(original, resent)
    }

    @Test
    @DisplayName("재발송의 조건이 어긋나면 기록도 남기지 않는다")
    fun leaveNoOperationWhenResendCountMoved() = runBlocking {
        val original = notificationPersistenceAdapter.save(processingNotification())
        val first = original.resend(NOW, "first")
        val stale = first.original.resend(NOW, "second").original.resend(NOW, "third")
        val firstOperation = NotificationOperation.resend(first, ADMIN_ID)
        adapter.saveResent(first, outboxOf(first.created), firstOperation)

        val saved = adapter.saveResent(stale, outboxOf(stale.created), NotificationOperation.resend(stale, ADMIN_ID))

        assertFalse(saved)
        assertNull(notificationPersistenceAdapter.findById(stale.created.id))
        assertEquals(listOf(firstOperation.id.id.toString()), operationIds())
    }

    @Test
    @DisplayName("재발송 기록의 key가 겹치면 예외를 던지고 아무것도 저장하지 않는다")
    fun failWhenOperationKeyIsTaken() = runBlocking {
        val original = notificationPersistenceAdapter.save(processingNotification())
        val resent = original.resend(NOW, "customer request")
        val operation = NotificationOperation.resend(resent, ADMIN_ID)
        mongoTemplate.insert(operationMapper.toDocument(operation)).awaitSingle()

        assertFailsWith<IllegalStateException> {
            adapter.saveResent(resent, outboxOf(resent.created), operation)
        }

        assertNull(notificationPersistenceAdapter.findById(resent.created.id))
        assertEquals(0, notificationPersistenceAdapter.findById(original.id)?.resendCount)
        assertEquals(0, mongoTemplate.count(Query(), NotificationOutboxDocument::class.java).awaitSingle())
    }

    private suspend fun assertNotResent(original: Notification, resent: ResentNotification) {
        assertNull(notificationPersistenceAdapter.findById(resent.created.id))
        assertEquals(0, notificationPersistenceAdapter.findById(original.id)?.resendCount)
        assertEquals(0, mongoTemplate.count(Query(), NotificationOutboxDocument::class.java).awaitSingle())
        assertEquals(emptyList(), operationIds())
    }

    private suspend fun operationIds(): List<String> {
        return mongoTemplate.findAll(NotificationOperationDocument::class.java).map { it.id }.collectList().awaitSingle()
    }

    private fun adapterSignallingRetry(retried: CompletableDeferred<Unit>): NotificationMongoResendPersistenceAdapter {
        var attempts = 0
        return adapterWith(notificationMapper = object : NotificationDocumentMapper() {
            override fun toDocument(notification: Notification): NotificationDocument {
                attempts += 1
                if (attempts == 2) {
                    retried.complete(Unit)
                }
                return super.toDocument(notification)
            }
        })
    }

    private fun adapterWith(
        notificationMapper: NotificationDocumentMapper = NotificationDocumentMapper(),
        outboxMapper: NotificationOutboxDocumentMapper = this.outboxMapper,
        operationMapper: NotificationOperationDocumentMapper = this.operationMapper,
    ): NotificationMongoResendPersistenceAdapter {
        return NotificationMongoResendPersistenceAdapter(
            mongoTemplate = mongoTemplate,
            notificationMapper = notificationMapper,
            outboxMapper = outboxMapper,
            operationMapper = operationMapper,
            transactionalOperator = transactionalOperator,
        )
    }

    private fun processingNotification(): Notification {
        return Notification.request(
            requestId = "request-1",
            requester = "notification-routing",
            channel = NotificationChannel.SLACK,
            recipientId = "user-1",
            message = "hello",
            origin = NotificationOrigin.NONE,
            now = NOW.minusSeconds(60),
        )
            .markProcessing(NOW.minusSeconds(30), "worker-1")
    }

    private fun outboxOf(notification: Notification): NotificationOutbox {
        return NotificationOutbox.create(
            notificationId = notification.id,
            topic = "notification.dispatch",
            partitionKey = notification.recipientId,
            eventPayload = """{"notificationId":"${notification.id.id}"}""",
            now = NOW,
        )
    }

    private companion object {
        const val CONCURRENT_RESENDS = 4
        val TIMEOUT: Duration = Duration.ofSeconds(10)
    }
}
