package me.rgunny.kachi.notification.routing.adapter.outbound.persistence.job

import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.runBlocking
import me.rgunny.kachi.notification.routing.adapter.outbound.persistence.JdbcTransactionRunner
import me.rgunny.kachi.notification.routing.adapter.outbound.persistence.PersistenceAdapterIntegrationTest
import me.rgunny.kachi.notification.routing.adapter.outbound.persistence.jooq.tables.RoutingJobs.ROUTING_JOBS
import me.rgunny.kachi.notification.routing.domain.RoutingJob
import me.rgunny.kachi.notification.routing.domain.RoutingJobKind
import me.rgunny.kachi.notification.routing.domain.RoutingJobStatus
import me.rgunny.kachi.notification.routing.exception.routing.RoutingJobConflictException
import me.rgunny.kachi.notification.routing.exception.routing.RoutingJobTransitionConflictException
import me.rgunny.kachi.notification.routing.support.RoutingTestFixture.NOW
import org.jooq.DSLContext
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired

@DisplayName("RoutingJobMysqlPersistenceAdapter 통합 테스트")
class RoutingJobMysqlPersistenceAdapterIntegrationTest : PersistenceAdapterIntegrationTest() {

    @Autowired
    private lateinit var adapter: RoutingJobMysqlPersistenceAdapter

    @Autowired
    private lateinit var dsl: DSLContext

    @Autowired
    private lateinit var transactionRunner: JdbcTransactionRunner

    @BeforeEach
    fun cleanUp() {
        runBlocking { transactionRunner.run { dsl.deleteFrom(ROUTING_JOBS).execute() } }
    }

    @Test
    @DisplayName("insert한 job을 eventKey로 찾는다")
    fun insertAndFind() = runBlocking {
        val job = RoutingJob.start("story-1:1", RoutingJobKind.SUMMARY, "story-1", NOW)

        adapter.insert(job)

        val found = adapter.findByEventKey("story-1:1")
        assertNotNull(found)
        assertEquals(job.id, found.id)
        assertEquals(RoutingJobStatus.STARTED, found.status)
        assertNull(adapter.findByEventKey("story-1:2"))
    }

    @Test
    @DisplayName("같은 eventKey를 다시 insert하면 RoutingJobConflictException이다")
    fun rejectDuplicateEventKey() = runBlocking {
        adapter.insert(RoutingJob.start("story-1:1", RoutingJobKind.SUMMARY, "story-1", NOW))

        val exception = assertFailsWith<RoutingJobConflictException> {
            adapter.insert(RoutingJob.start("story-1:1", RoutingJobKind.SUMMARY, "story-1", NOW.plusSeconds(1)))
        }

        assertEquals("story-1:1", exception.eventKey)
        assertEquals(1, transactionRunner.run { dsl.fetchCount(ROUTING_JOBS) })
    }

    @Test
    @DisplayName("같은 eventKey를 동시에 insert하면 하나만 저장되고 나머지는 RoutingJobConflictException이다")
    fun keepOneOfConcurrentInserts() = runBlocking {
        val results = coroutineScope {
            List(3) {
                async(Dispatchers.Default) {
                    runCatching { adapter.insert(RoutingJob.start("story-1:1", RoutingJobKind.SUMMARY, "story-1", NOW)) }
                }
            }.awaitAll()
        }

        assertEquals(1, results.count { it.isSuccess })
        assertEquals(2, results.count { it.exceptionOrNull() is RoutingJobConflictException })
        assertEquals(1, transactionRunner.run { dsl.fetchCount(ROUTING_JOBS) })
    }

    @Test
    @DisplayName("cursor가 null인 STARTED에서의 첫 advance가 저장된다")
    fun saveFirstAdvance() = runBlocking {
        val job = adapter.insert(RoutingJob.start("story-1:1", RoutingJobKind.SUMMARY, "story-1", NOW))

        val saved = adapter.saveTransition(job, job.advance("cursor-1", 3, 3, NOW.plusSeconds(1)))

        assertEquals("cursor-1", saved.cursor)
        val found = adapter.findByEventKey("story-1:1")!!
        assertEquals(RoutingJobStatus.STARTED, found.status)
        assertEquals("cursor-1", found.cursor)
        assertEquals(3, found.targetCount)
        assertEquals(3, found.publishedCount)
        assertEquals(NOW.plusSeconds(1), found.updatedAt)
        assertNull(found.completedAt)
    }

    @Test
    @DisplayName("전이 저장이 cursor와 카운트를 반영한다")
    fun saveTransitions() = runBlocking {
        val job = adapter.insert(RoutingJob.start("story-1:1", RoutingJobKind.SUMMARY, "story-1", NOW))
        val first = adapter.saveTransition(job, job.advance("cursor-1", 3, 3, NOW.plusSeconds(1)))
        val second = adapter.saveTransition(first, first.advance("cursor-2", 2, 1, NOW.plusSeconds(2)))

        adapter.saveTransition(second, second.complete(1, 1, NOW.plusSeconds(5)))

        val found = adapter.findByEventKey("story-1:1")!!
        assertEquals(RoutingJobStatus.COMPLETED, found.status)
        assertNull(found.cursor)
        assertEquals(6, found.targetCount)
        assertEquals(5, found.publishedCount)
        assertEquals(NOW.plusSeconds(5), found.updatedAt)
        assertEquals(NOW.plusSeconds(5), found.completedAt)
        assertEquals(NOW, found.createdAt)
    }

    @Test
    @DisplayName("묵은 cursor를 기대하는 advance 저장은 예외이고 행이 바뀌지 않는다")
    fun rejectStaleCursor() = runBlocking {
        val job = adapter.insert(RoutingJob.start("story-1:1", RoutingJobKind.SUMMARY, "story-1", NOW))
        val first = adapter.saveTransition(job, job.advance("cursor-1", 3, 3, NOW.plusSeconds(1)))
        adapter.saveTransition(first, first.advance("cursor-2", 2, 2, NOW.plusSeconds(2)))

        val exception = assertFailsWith<RoutingJobTransitionConflictException> {
            adapter.saveTransition(first, first.advance("cursor-2-late", 4, 4, NOW.plusSeconds(3)))
        }

        assertEquals("story-1:1", exception.eventKey)
        assertEquals("cursor-1", exception.expectedCursor)
        val found = adapter.findByEventKey("story-1:1")!!
        assertEquals(RoutingJobStatus.STARTED, found.status)
        assertEquals("cursor-2", found.cursor)
        assertEquals(5, found.targetCount)
        assertEquals(5, found.publishedCount)
        assertEquals(NOW.plusSeconds(2), found.updatedAt)
    }

    @Test
    @DisplayName("COMPLETED 뒤의 늦은 advance 저장은 예외이고 행이 COMPLETED로 남는다")
    fun rejectAdvanceAfterCompleted() = runBlocking {
        val job = adapter.insert(RoutingJob.start("story-1:1", RoutingJobKind.SUMMARY, "story-1", NOW))
        adapter.saveTransition(job, job.complete(3, 3, NOW.plusSeconds(5)))

        assertFailsWith<RoutingJobTransitionConflictException> {
            adapter.saveTransition(job, job.advance("cursor-1", 1, 1, NOW.plusSeconds(6)))
        }

        val found = adapter.findByEventKey("story-1:1")!!
        assertEquals(RoutingJobStatus.COMPLETED, found.status)
        assertNull(found.cursor)
        assertEquals(3, found.targetCount)
        assertEquals(3, found.publishedCount)
        assertEquals(NOW.plusSeconds(5), found.updatedAt)
        assertEquals(NOW.plusSeconds(5), found.completedAt)
    }
}
