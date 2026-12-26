package me.rgunny.kachi.e2e

import me.rgunny.kachi.e2e.support.KachiCluster
import me.rgunny.kachi.e2e.support.KachiInfrastructure
import org.junit.jupiter.api.BeforeAll
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.TestInstance
import java.sql.Connection
import java.sql.SQLException
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class NotificationDatabaseE2ETest {
    private lateinit var infrastructure: KachiInfrastructure

    @BeforeAll
    fun connectCluster() {
        infrastructure = KachiCluster.shared().infrastructure
    }

    @Test
    @DisplayName("notification-service 계정이 만든 테이블에 worker 계정은 행만 읽고 쓴다")
    fun workerAccountCannotChangeSchema() {
        service().use { service ->
            service.execute("CREATE TABLE account_check (id INT PRIMARY KEY)")
            try {
                worker().use { worker ->
                    worker.execute("INSERT INTO account_check VALUES (1)")
                    assertEquals(1, worker.countRows("account_check"))
                    assertDenied { worker.execute("CREATE TABLE worker_table (id INT PRIMARY KEY)") }
                    assertDenied { worker.execute("DROP TABLE account_check") }
                }
            } finally {
                service.execute("DROP TABLE account_check")
            }
        }
    }

    @Test
    @DisplayName("알림 계정과 라우팅 계정은 서로의 데이터베이스에 붙지 못한다")
    fun accountsAreIsolatedByDatabase() {
        routing().use { it.execute("SELECT 1") }

        assertDenied { service(ROUTING_DATABASE).close() }
        assertDenied { worker(ROUTING_DATABASE).close() }
        assertDenied { routing(NOTIFICATION_DATABASE).close() }
    }

    private fun assertDenied(action: () -> Unit) {
        val error = assertFailsWith<SQLException> { action() }
        assertEquals(ACCESS_DENIED_SQL_STATE, error.sqlState)
    }

    private fun service(database: String = NOTIFICATION_DATABASE): Connection {
        return infrastructure.mysqlConnection(
            database, "kachi_notification_service", KachiInfrastructure.NOTIFICATION_SERVICE_MYSQL_PASSWORD
        )
    }

    private fun worker(database: String = NOTIFICATION_DATABASE): Connection {
        return infrastructure.mysqlConnection(
            database, "kachi_notification_worker", KachiInfrastructure.NOTIFICATION_WORKER_MYSQL_PASSWORD
        )
    }

    private fun routing(database: String = ROUTING_DATABASE): Connection {
        return infrastructure.mysqlConnection(
            database, "kachi_notification_routing", KachiInfrastructure.NOTIFICATION_ROUTING_MYSQL_PASSWORD
        )
    }

    private fun Connection.execute(sql: String) {
        createStatement().use { it.execute(sql) }
    }

    private fun Connection.countRows(table: String): Int {
        return createStatement().use { statement ->
            statement.executeQuery("SELECT COUNT(*) FROM $table").use { rows ->
                rows.next()
                rows.getInt(1)
            }
        }
    }

    private companion object {
        const val NOTIFICATION_DATABASE = "kachi_notification"
        const val ROUTING_DATABASE = "kachi_notification_routing"

        // MySQL의 권한 거부(1142 테이블 명령, 1044 데이터베이스 접근)
        const val ACCESS_DENIED_SQL_STATE = "42000"
    }
}
