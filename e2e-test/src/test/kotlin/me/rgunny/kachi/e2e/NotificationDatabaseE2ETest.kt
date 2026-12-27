package me.rgunny.kachi.e2e

import me.rgunny.kachi.e2e.support.KachiCluster
import me.rgunny.kachi.e2e.support.KachiCluster.Companion.NOTIFICATION_DATABASE
import me.rgunny.kachi.e2e.support.KachiCluster.Companion.NOTIFICATION_ROUTING_DATABASE
import me.rgunny.kachi.e2e.support.KachiCluster.Companion.NOTIFICATION_ROUTING_MYSQL_USER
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
    @DisplayName("notification-service 계정이 만든 테이블에서 worker 계정은 행을 읽고 더하고 고치기만 한다")
    fun workerAccountOnlyReadsAndWritesRows() {
        service().use { service ->
            service.execute("CREATE TABLE account_check (id INT PRIMARY KEY)")
            try {
                worker().use { worker ->
                    worker.execute("INSERT INTO account_check VALUES (1)")
                    assertEquals(1, worker.countRows("account_check"))
                    worker.execute("UPDATE account_check SET id = 2")
                    assertDenied(TABLE_ACCESS_DENIED) { worker.execute("DELETE FROM account_check") }
                    assertDenied(TABLE_ACCESS_DENIED) { worker.execute("CREATE TABLE worker_table (id INT PRIMARY KEY)") }
                    assertDenied(TABLE_ACCESS_DENIED) { worker.execute("DROP TABLE account_check") }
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

        assertDenied(DATABASE_ACCESS_DENIED) { service(NOTIFICATION_ROUTING_DATABASE).close() }
        assertDenied(DATABASE_ACCESS_DENIED) { worker(NOTIFICATION_ROUTING_DATABASE).close() }
        assertDenied(DATABASE_ACCESS_DENIED) { routing(NOTIFICATION_DATABASE).close() }
    }

    @Test
    @DisplayName("스크립트를 다시 실행하면 데이터가 남고 계정의 비밀번호만 새 값이 된다")
    fun rerunKeepsDataAndUpdatesPassword() {
        val newPassword = "new'pass\\word\""
        service().use { service ->
            service.execute("CREATE TABLE rerun_check (id INT PRIMARY KEY)")
            service.execute("INSERT INTO rerun_check VALUES (1)")
            try {
                infrastructure.rerunNotificationDatabaseScript(newPassword)

                worker(password = newPassword).use { assertEquals(1, it.countRows("rerun_check")) }
            } finally {
                infrastructure.rerunNotificationDatabaseScript(KachiInfrastructure.NOTIFICATION_WORKER_MYSQL_PASSWORD)
                service.execute("DROP TABLE rerun_check")
            }
        }
    }

    @Test
    @DisplayName("비밀번호가 비어 있으면 그 계정을 만들지 않고 다른 계정은 그대로 둔다")
    fun emptyPasswordSkipsAccount() {
        root().use { it.execute("DROP USER 'kachi_notification_worker'@'%'") }
        try {
            infrastructure.rerunNotificationDatabaseScript(workerPassword = "")

            assertDenied(LOGIN_DENIED) { worker().close() }
            assertDenied(LOGIN_DENIED) { worker(password = "").close() }
            service().use { it.execute("SELECT 1") }
        } finally {
            infrastructure.rerunNotificationDatabaseScript(KachiInfrastructure.NOTIFICATION_WORKER_MYSQL_PASSWORD)
        }
    }

    private fun assertDenied(errorCode: Int, action: () -> Unit) {
        val error = assertFailsWith<SQLException> { action() }
        assertEquals(errorCode, error.errorCode)
    }

    private fun root(): Connection {
        return infrastructure.mysqlConnection(NOTIFICATION_DATABASE, "root", KachiInfrastructure.MYSQL_PASSWORD)
    }

    private fun service(database: String = NOTIFICATION_DATABASE): Connection {
        return infrastructure.mysqlConnection(
            database, "kachi_notification_service", KachiInfrastructure.NOTIFICATION_SERVICE_MYSQL_PASSWORD
        )
    }

    private fun worker(
        database: String = NOTIFICATION_DATABASE,
        password: String = KachiInfrastructure.NOTIFICATION_WORKER_MYSQL_PASSWORD
    ): Connection {
        return infrastructure.mysqlConnection(database, "kachi_notification_worker", password)
    }

    private fun routing(database: String = NOTIFICATION_ROUTING_DATABASE): Connection {
        return infrastructure.mysqlConnection(
            database, NOTIFICATION_ROUTING_MYSQL_USER, KachiInfrastructure.NOTIFICATION_ROUTING_MYSQL_PASSWORD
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
        // MySQL의 오류 번호
        const val DATABASE_ACCESS_DENIED = 1044
        const val LOGIN_DENIED = 1045
        const val TABLE_ACCESS_DENIED = 1142
    }
}
