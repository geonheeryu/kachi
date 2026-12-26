package me.rgunny.kachi.notification.routing.adapter.outbound.persistence

import java.util.UUID
import javax.sql.DataSource
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue
import kotlinx.coroutines.runBlocking
import me.rgunny.kachi.notification.routing.adapter.outbound.persistence.job.RoutingJobRecordMapper
import me.rgunny.kachi.notification.routing.adapter.outbound.persistence.jooq.tables.RoutingJobs.ROUTING_JOBS
import me.rgunny.kachi.notification.routing.domain.RoutingJob
import me.rgunny.kachi.notification.routing.domain.RoutingJobKind
import me.rgunny.kachi.notification.routing.support.RoutingTestFixture.NOW
import org.jooq.DSLContext
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired

@DisplayName("JdbcTransactionRunner 통합 테스트")
class JdbcTransactionRunnerIntegrationTest : PersistenceAdapterIntegrationTest() {

    @Autowired
    private lateinit var transactionRunner: JdbcTransactionRunner

    @Autowired
    private lateinit var dsl: DSLContext

    @Autowired
    private lateinit var mapper: RoutingJobRecordMapper

    @Autowired
    private lateinit var dataSource: DataSource

    @Test
    @DisplayName("블록은 JDBC 전용 platform thread에서 돈다")
    fun runOnJdbcThread() = runBlocking {
        val thread = transactionRunner.run { Thread.currentThread() }

        assertTrue(thread.name.startsWith("jdbc-"))
        assertTrue(!thread.isVirtual)
    }

    @Test
    @DisplayName("블록이 예외를 던지면 앞서 쓴 행도 남지 않는다")
    fun rollbackOnException() = runBlocking {
        val eventKey = "rollback-${UUID.randomUUID()}"
        val record = mapper.toRecord(RoutingJob.start(eventKey, RoutingJobKind.SUMMARY, "story-1", NOW))

        assertFailsWith<IllegalStateException> {
            transactionRunner.run {
                dsl.insertInto(ROUTING_JOBS).set(record).execute()
                error("failure after insert")
            }
        }

        assertEquals(0, transactionRunner.run { dsl.fetchCount(ROUTING_JOBS, ROUTING_JOBS.EVENT_KEY.eq(eventKey)) })
    }

    @Test
    @DisplayName("연결은 autoCommit이 꺼져 있고 응답을 10초까지 기다린다")
    fun configureConnection() {
        dataSource.connection.use { connection ->
            assertEquals(false, connection.autoCommit)
            assertEquals(10_000, connection.networkTimeout)
        }
    }
}
