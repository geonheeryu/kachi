package me.rgunny.kachi.notification.service.adapter.outbound.persistence.dlt

import java.time.Duration
import java.time.Instant
import java.util.UUID
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.launch
import kotlinx.coroutines.reactor.awaitSingle
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import me.rgunny.kachi.notification.domain.NotificationDltMessage
import me.rgunny.kachi.notification.domain.NotificationDltMessageId
import me.rgunny.kachi.notification.domain.NotificationDltMessageStatus
import me.rgunny.kachi.notification.domain.NotificationOperation
import me.rgunny.kachi.notification.service.adapter.outbound.persistence.PersistenceAdapterIntegrationTest
import me.rgunny.kachi.notification.service.adapter.outbound.persistence.dlt.NotificationDltMessageDocument
import me.rgunny.kachi.notification.service.adapter.outbound.persistence.operation.NotificationOperationDocument
import me.rgunny.kachi.notification.service.adapter.outbound.persistence.operation.NotificationOperationDocumentMapper
import me.rgunny.kachi.notification.service.fixture.NotificationServiceTestFixture.ADMIN_ID
import me.rgunny.kachi.notification.service.fixture.NotificationServiceTestFixture.NOW
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.data.mongodb.core.ReactiveMongoTemplate
import org.springframework.data.mongodb.core.query.Criteria
import org.springframework.data.mongodb.core.query.Query
import org.springframework.data.mongodb.core.query.Update
import org.springframework.transaction.reactive.TransactionCallback
import org.springframework.transaction.reactive.TransactionalOperator
import org.springframework.transaction.reactive.executeAndAwait
import reactor.core.publisher.Flux

@DisplayName("NotificationMongoDltMessageAdminPersistenceAdapter 통합 테스트")
class NotificationMongoDltMessageAdminPersistenceAdapterIntegrationTest : PersistenceAdapterIntegrationTest() {

    @Autowired
    private lateinit var adapter: NotificationMongoDltMessageAdminPersistenceAdapter

    @Autowired
    private lateinit var mapper: NotificationDltMessageDocumentMapper

    @Autowired
    private lateinit var transactionalOperator: TransactionalOperator

    @Autowired
    private lateinit var mongoTemplate: ReactiveMongoTemplate

    @BeforeEach
    fun cleanUp() {
        mongoTemplate.remove(Query(), NotificationDltMessageDocument::class.java).block()
        mongoTemplate.remove(Query(), NotificationOperationDocument::class.java).block()
    }

    @Test
    @DisplayName("PENDING DLT 메시지를 실패 시각 최신순으로 조회한다")
    fun findByStatus() = runBlocking {
        val older = document(originalOffset = 100, deadLetteredAt = NOW.minusSeconds(60))
        val newer = document(originalOffset = 101, deadLetteredAt = NOW)
        val discarded = document(
            originalOffset = 102,
            deadLetteredAt = NOW.plusSeconds(60),
            status = NotificationDltMessageStatus.DISCARDED,
            discardedAt = NOW.plusSeconds(70),
            discardReason = "operator discard",
        )
        mongoTemplate.insertAll(listOf(older, newer, discarded)).collectList().block()

        val result = adapter.findByStatus(NotificationDltMessageStatus.PENDING, batchSize = 10)

        assertEquals(listOf(101L, 100L), result.map { it.originalOffset })
        assertEquals(listOf(NotificationDltMessageStatus.PENDING, NotificationDltMessageStatus.PENDING), result.map { it.status })
    }

    @Test
    @DisplayName("DLT 메시지를 id로 조회한다")
    fun findById() = runBlocking {
        val document = document(originalOffset = 100, deadLetteredAt = NOW)
        mongoTemplate.insert(document).block()

        val result = adapter.findById(NotificationDltMessageId.of(UUID.fromString(document.id)))

        assertNotNull(result)
        assertEquals(100, result.originalOffset)
        assertEquals("""{"notificationId":"n100"}""", result.payload)
    }

    @Test
    @DisplayName("존재하지 않는 DLT 메시지는 null을 반환한다")
    fun findByIdNotFound() = runBlocking {
        val result = adapter.findById(NotificationDltMessageId.fromOriginalRecord("notification.dispatch", 0, 404))

        assertNull(result)
    }

    @Test
    @DisplayName("PENDING DLT 메시지를 DISCARDED로 조건부 갱신한다")
    fun discardIfPending() = runBlocking {
        val document = document(originalOffset = 100, deadLetteredAt = NOW)
        mongoTemplate.insert(document).block()
        val message = adapter.findById(NotificationDltMessageId.of(UUID.fromString(document.id)))
        assertNotNull(message)
        val discarded = message.discard(NOW.plusSeconds(10), "operator discard")

        val result = adapter.discardIfPending(discarded, NotificationOperation.discardDltMessage(message, discarded, ADMIN_ID))

        assertNotNull(result)
        assertEquals(NotificationDltMessageStatus.DISCARDED, result.status)
        assertEquals(NOW.plusSeconds(10), result.discardedAt)
        assertEquals("operator discard", result.discardReason)
    }

    @Test
    @DisplayName("PENDING 조건이 불일치하면 DLT 메시지를 폐기하지 않는다")
    fun discardIfPendingMismatch() = runBlocking {
        val document = document(
            originalOffset = 100,
            deadLetteredAt = NOW,
            status = NotificationDltMessageStatus.DISCARDED,
            discardedAt = NOW.plusSeconds(5),
            discardReason = "already discarded",
        )
        mongoTemplate.insert(document).block()
        val message = adapter.findById(NotificationDltMessageId.of(UUID.fromString(document.id)))
        assertNotNull(message)

        val result = adapter.discardIfPending(message, NotificationOperation.discardDltMessage(message, message, ADMIN_ID))

        assertNull(result)
    }

    @Test
    @DisplayName("DLT 폐기와 그 기록을 함께 저장한다")
    fun discardWithOperation() = runBlocking {
        val pending = savedPending()
        val discarded = pending.discard(NOW, "stale message")
        val operation = NotificationOperation.discardDltMessage(pending, discarded, ADMIN_ID)

        val saved = adapter.discardIfPending(discarded, operation)

        assertEquals(NotificationDltMessageStatus.DISCARDED, saved?.status)
        assertEquals(listOf(operation.id.id.toString()), operationIds())
    }

    @Test
    @DisplayName("DLT 폐기의 기록을 저장하지 못하면 폐기도 저장하지 않는다")
    fun rollbackWhenOperationSaveFails() = runBlocking {
        val pending = savedPending()
        val discarded = pending.discard(NOW, "stale message")
        val failingAdapter = NotificationMongoDltMessageAdminPersistenceAdapter(
            mongoTemplate = mongoTemplate,
            mapper = mapper,
            operationMapper = object : NotificationOperationDocumentMapper() {
                override fun toDocument(operation: NotificationOperation): NotificationOperationDocument {
                    throw IllegalStateException("operation save failure")
                }
            },
            transactionalOperator = transactionalOperator,
        )

        assertFailsWith<IllegalStateException> {
            failingAdapter.discardIfPending(discarded, NotificationOperation.discardDltMessage(pending, discarded, ADMIN_ID))
        }

        assertEquals(NotificationDltMessageStatus.PENDING, adapter.findById(pending.id)?.status)
        assertEquals(emptyList(), operationIds())
    }

    @Test
    @DisplayName("DLT 폐기의 조건이 어긋나면 기록도 남기지 않는다")
    fun leaveNoOperationWhenAlreadyDiscarded() = runBlocking {
        val pending = savedPending()
        val discarded = pending.discard(NOW, "stale message")
        val first = NotificationOperation.discardDltMessage(pending, discarded, ADMIN_ID)
        adapter.discardIfPending(discarded, first)

        val saved = adapter.discardIfPending(discarded, NotificationOperation.discardDltMessage(pending, discarded, ADMIN_ID))

        assertNull(saved)
        assertEquals(listOf(first.id.id.toString()), operationIds())
    }

    @Test
    @DisplayName("같은 DLT 메시지의 폐기가 겹치면 하나만 저장하고 기록도 하나만 남긴다")
    fun saveOnlyOneOfConcurrentDiscards() = runBlocking {
        val pending = savedPending()

        val saved = List(CONCURRENT_DISCARDS) {
            async(Dispatchers.IO) {
                val discarded = pending.discard(NOW, "stale message")
                adapter.discardIfPending(discarded, NotificationOperation.discardDltMessage(pending, discarded, ADMIN_ID))
            }
        }.awaitAll()

        assertEquals(1, saved.count { it != null })
        assertEquals(1, operationIds().size)
    }

    @Test
    @DisplayName("다른 폐기가 끝나기를 기다린 폐기는 다시 하면서 이미 닫힌 메시지를 보고 null을 반환한다")
    fun returnNullAfterWriteConflict() = runBlocking {
        val pending = savedPending()
        val discarded = pending.discard(NOW, "stale message")
        val firstWrote = CompletableDeferred<Unit>()
        val retried = CompletableDeferred<Unit>()
        val first = launch(Dispatchers.IO) {
            transactionalOperator.executeAndAwait {
                mongoTemplate.updateFirst(
                    Query.query(Criteria.where("_id").`is`(pending.id.id.toString())),
                    Update().set("status", NotificationDltMessageStatus.DISCARDED.name)
                        .set("discardedAt", NOW).set("discardReason", "stale message"),
                    NotificationDltMessageDocument::class.java,
                ).awaitSingle()
                firstWrote.complete(Unit)
                retried.await()
            }
        }
        withTimeout(TIMEOUT.toMillis()) { firstWrote.await() }

        val saved = adapterSignallingRetry(retried)
            .discardIfPending(discarded, NotificationOperation.discardDltMessage(pending, discarded, ADMIN_ID))
        first.join()

        assertNull(saved)
        assertEquals(emptyList(), operationIds())
    }

    private fun adapterSignallingRetry(
        retried: CompletableDeferred<Unit>,
    ): NotificationMongoDltMessageAdminPersistenceAdapter {
        var attempts = 0
        return NotificationMongoDltMessageAdminPersistenceAdapter(
            mongoTemplate = mongoTemplate,
            mapper = mapper,
            operationMapper = NotificationOperationDocumentMapper(),
            transactionalOperator = object : TransactionalOperator {
                override fun <T : Any> execute(action: TransactionCallback<T>): Flux<T> {
                    attempts += 1
                    if (attempts == 2) {
                        retried.complete(Unit)
                    }
                    return transactionalOperator.execute(action)
                }
            },
        )
    }

    private suspend fun savedPending(): NotificationDltMessage {
        val document = document(originalOffset = 100, deadLetteredAt = NOW)
        mongoTemplate.insert(document).block()

        return assertNotNull(adapter.findById(NotificationDltMessageId.of(UUID.fromString(document.id))))
    }

    private fun operationIds(): List<String> {
        return mongoTemplate.findAll(NotificationOperationDocument::class.java).map { it.id }.collectList().block().orEmpty()
    }

    private fun document(
        originalOffset: Long,
        deadLetteredAt: Instant,
        status: NotificationDltMessageStatus = NotificationDltMessageStatus.PENDING,
        discardedAt: Instant? = null,
        discardReason: String? = null,
        reprocessedAt: Instant? = null,
        reprocessReason: String? = null,
    ): NotificationDltMessageDocument {
        return NotificationDltMessageDocument(
            id = UUID.nameUUIDFromBytes("notification.dispatch:0:$originalOffset".toByteArray()).toString(),
            originalTopic = "notification.dispatch",
            originalPartition = 0,
            originalOffset = originalOffset,
            originalTimestamp = deadLetteredAt.minusSeconds(1),
            dltTopic = "notification.dispatch.dlt",
            dltPartition = 0,
            dltOffset = originalOffset + 100,
            consumerGroup = "notification-worker",
            messageKey = "key-$originalOffset",
            payload = """{"notificationId":"n$originalOffset"}""",
            exceptionFqcn = "java.net.SocketTimeoutException",
            exceptionMessage = "timeout",
            deadLetteredAt = deadLetteredAt,
            storedAt = deadLetteredAt.plusSeconds(1),
            discardedAt = discardedAt,
            discardReason = discardReason,
            reprocessedAt = reprocessedAt,
            reprocessReason = reprocessReason,
            status = status.name,
        )
    }

    private companion object {
        val TIMEOUT: Duration = Duration.ofSeconds(10)
        const val CONCURRENT_DISCARDS = 4
    }
}
