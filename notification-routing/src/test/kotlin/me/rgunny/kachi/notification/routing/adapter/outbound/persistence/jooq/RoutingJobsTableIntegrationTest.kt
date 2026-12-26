package me.rgunny.kachi.notification.routing.adapter.outbound.persistence.jooq

import me.rgunny.kachi.notification.routing.adapter.outbound.persistence.jooq.tables.RoutingJobs.ROUTING_JOBS
import org.flywaydb.core.Flyway
import org.jooq.DSLContext
import org.jooq.SQLDialect
import org.jooq.exception.IntegrityConstraintViolationException
import org.jooq.impl.DSL
import org.junit.jupiter.api.AfterAll
import org.junit.jupiter.api.BeforeAll
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.TestInstance
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.ValueSource
import org.testcontainers.mysql.MySQLContainer
import java.sql.DriverManager
import java.time.Instant
import java.util.UUID
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull

@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class RoutingJobsTableIntegrationTest {
    private val mysql = MySQLContainer("mysql:8.4")

    @BeforeAll
    fun startMysql() {
        mysql.start()
        Flyway.configure().dataSource(mysql.jdbcUrl, mysql.username, mysql.password).load().migrate()
    }

    @AfterAll
    fun stopMysql() {
        mysql.stop()
    }

    @ParameterizedTest
    @ValueSource(strings = ["Asia/Seoul", "UTC", "America/New_York"])
    @DisplayName("접속 시간대와 관계없이 시각을 UTC로 저장하고 마이크로초 아래는 버린다")
    fun storesInstantAsUtc(connectionTimeZone: String) = withDsl(connectionTimeZone) { dsl ->
        val id = UUID.randomUUID()

        dsl.insertJob(id, eventKey = "time-$id", createdAt = Instant.parse("2026-03-08T02:30:03.123456789Z"))

        val job = dsl.selectFrom(ROUTING_JOBS).where(ROUTING_JOBS.ID.eq(id)).fetchSingle()
        val storedText = dsl.select(ROUTING_JOBS.CREATED_AT.cast(String::class.java))
            .from(ROUTING_JOBS).where(ROUTING_JOBS.ID.eq(id)).fetchSingle().value1()
        assertEquals(id, job.id)
        assertEquals(Instant.parse("2026-03-08T02:30:03.123456Z"), job.createdAt)
        assertEquals("2026-03-08 02:30:03.123456", storedText)
        assertNull(job.completedAt)
    }

    @Test
    @DisplayName("저장한 시각을 조건으로 넘기면 같은 행을 찾는다")
    fun findsRowByInstant() = withDsl("UTC") { dsl ->
        val id = UUID.randomUUID()
        val createdAt = Instant.parse("2026-12-26T00:00:00.987654999Z")
        dsl.insertJob(id, eventKey = "find-$id", createdAt = createdAt)

        val found = dsl.fetchCount(ROUTING_JOBS, ROUTING_JOBS.ID.eq(id).and(ROUTING_JOBS.CREATED_AT.eq(createdAt)))

        assertEquals(1, found)
    }

    @Test
    @DisplayName("같은 event_key는 한 번만 저장한다")
    fun rejectsDuplicateEventKey() = withDsl("UTC") { dsl ->
        val eventKey = "duplicate-${UUID.randomUUID()}"
        dsl.insertJob(UUID.randomUUID(), eventKey, createdAt = NOW)

        assertFailsWith<IntegrityConstraintViolationException> {
            dsl.insertJob(UUID.randomUUID(), eventKey, createdAt = NOW)
        }
        dsl.insertJob(UUID.randomUUID(), eventKey.uppercase(), createdAt = NOW)
    }

    private fun DSLContext.insertJob(id: UUID, eventKey: String, createdAt: Instant) {
        insertInto(ROUTING_JOBS)
            .set(ROUTING_JOBS.ID, id)
            .set(ROUTING_JOBS.EVENT_KEY, eventKey)
            .set(ROUTING_JOBS.KIND, "SUMMARY")
            .set(ROUTING_JOBS.STORY_ID, UUID.randomUUID().toString())
            .set(ROUTING_JOBS.STATUS, "STARTED")
            .set(ROUTING_JOBS.TARGET_COUNT, 0)
            .set(ROUTING_JOBS.PUBLISHED_COUNT, 0)
            .set(ROUTING_JOBS.CREATED_AT, createdAt)
            .set(ROUTING_JOBS.UPDATED_AT, createdAt)
            .set(ROUTING_JOBS.COMPLETED_AT, null as Instant?)
            .execute()
    }

    private fun withDsl(connectionTimeZone: String, action: (DSLContext) -> Unit) {
        val url = mysql.withUrlParam("connectionTimeZone", connectionTimeZone).jdbcUrl
        DriverManager.getConnection(url, mysql.username, mysql.password).use { connection ->
            action(DSL.using(connection, SQLDialect.MYSQL))
        }
    }

    private companion object {
        val NOW: Instant = Instant.parse("2026-12-26T00:00:00Z")
    }
}
