package me.rgunny.kachi.experiments.notificationdbaccess

import java.sql.Connection
import java.sql.DriverManager

/** 재는 풀과 따로 root로 접속해 테이블 준비, 서버 관찰, 정합성 확인을 하는 접속. */
class AdminDatabase(private val target: DatabaseTarget) : AutoCloseable {

    private val connection: Connection = DriverManager.getConnection(target.jdbcUrl, "root", target.rootPassword)

    /** 테이블을 다시 만들고 시나리오가 쓸 행을 채우는 함수. */
    fun prepare(scenario: Scenario, rows: Int) {
        execute("DROP TABLE IF EXISTS notification, notification_history, notification_outbox")
        execute("RESET MASTER")
        TABLES.forEach(::execute)
        execute("SET SESSION cte_max_recursion_depth = $SEED_CHUNK")
        val initialStatus = if (scenario == Scenario.BATCH) "REQUESTED" else "PUBLISHED"
        (0 until rows step SEED_CHUNK).forEach { offset ->
            val size = minOf(SEED_CHUNK, rows - offset)
            execute(seedNotifications(offset, size, initialStatus))
            if (scenario == Scenario.BATCH) {
                execute(seedOutbox(offset, size))
            }
        }
        execute("ANALYZE TABLE notification, notification_history, notification_outbox")
    }

    /**
     * 실험 계정으로 한 번 로그인하는 함수.
     *
     * r2dbc-mysql은 TLS 없이 `caching_sha2_password` full authentication을 하지 못해 서버에 인증 캐시가 있어야 한다.
     */
    fun primeAuthenticationCache() {
        DriverManager.getConnection(target.jdbcUrl, target.user, target.password).close()
    }

    /** 서버가 시작한 뒤 받은 문장 수를 읽는 함수. */
    fun findQuestions(): Long = longOf("SELECT VARIABLE_VALUE FROM performance_schema.global_status WHERE VARIABLE_NAME = 'Questions'")

    fun findServerVersion(): String = connection.metaData.databaseProductVersion

    /** 실험 계정의 접속이 연 채 둔 InnoDB 트랜잭션 수를 세는 함수. */
    fun countOpenInnodbTransactions(): Long = longOf(
        """
        SELECT COUNT(*) FROM information_schema.innodb_trx t
        JOIN performance_schema.threads p ON p.PROCESSLIST_ID = t.trx_mysql_thread_id
        WHERE p.PROCESSLIST_USER = '${target.user}'""",
    )

    /**
     * 실험 계정의 접속에서 끝나지 않은 트랜잭션 수를 세는 함수.
     *
     * BEGIN만 하고 테이블을 읽지 않은 트랜잭션은 `innodb_trx`에 나오지 않아 따로 센다.
     */
    fun countActiveTransactions(): Long = longOf(
        """
        SELECT COUNT(*) FROM performance_schema.events_transactions_current e
        JOIN performance_schema.threads p ON p.THREAD_ID = e.THREAD_ID
        WHERE e.STATE = 'ACTIVE' AND p.PROCESSLIST_USER = '${target.user}'""",
    )

    /** 끝난 뒤의 행 수를 읽고 상태와 이력이 어긋난 곳을 찾는 함수. */
    fun checkConsistency(rows: Int): Consistency {
        val statuses = countsOf("SELECT status, COUNT(*) FROM notification GROUP BY status")
        val outbox = countsOf("SELECT status, COUNT(*) FROM notification_outbox GROUP BY status")
        val histories = countsOf(
            "SELECT CONCAT(from_status, '>', to_status), COUNT(*) FROM notification_history GROUP BY from_status, to_status",
        )
        val sent = statuses["SENT"] ?: 0
        val processing = statuses["PROCESSING"] ?: 0
        val published = histories["REQUESTED>PUBLISHED"] ?: 0
        val brokenMultiGroups = longOf(
            """
            SELECT COUNT(*) FROM (
                SELECT notification_id FROM notification_history WHERE from_status = 'MULTI'
                GROUP BY notification_id HAVING COUNT(*) <> ${Sql.HISTORIES_PER_MULTI}
            ) broken""",
        )

        val violations = buildList {
            expect("notification rows", rows.toLong(), statuses.values.sum())
            expect("claim histories", processing + sent, histories["PUBLISHED>PROCESSING"] ?: 0)
            expect("sent histories", sent, histories["PROCESSING>SENT"] ?: 0)
            expect("dispatch attempts", sent, longOf("SELECT COALESCE(SUM(dispatch_attempts), 0) FROM notification"))
            expect("broken multi groups", 0, brokenMultiGroups)
            if (outbox.isNotEmpty()) {
                expect("published notifications", published, statuses["PUBLISHED"] ?: 0)
                expect("published outbox", published, outbox["PUBLISHED"] ?: 0)
            }
        }
        return Consistency(statuses, outbox, histories, violations)
    }

    override fun close() = connection.close()

    private fun MutableList<String>.expect(name: String, expected: Long, actual: Long) {
        if (expected != actual) {
            add("$name: expected $expected but was $actual")
        }
    }

    private fun execute(sql: String) {
        connection.createStatement().use { it.execute(sql) }
    }

    private fun longOf(sql: String): Long = connection.createStatement().use { statement ->
        statement.executeQuery(sql).use { rows ->
            rows.next()
            rows.getLong(1)
        }
    }

    private fun countsOf(sql: String): Map<String, Long> = connection.createStatement().use { statement ->
        statement.executeQuery(sql).use { rows ->
            buildMap {
                while (rows.next()) {
                    put(rows.getString(1), rows.getLong(2))
                }
            }
        }
    }

    private companion object {

        const val SEED_CHUNK = 50_000

        val TABLES = listOf(
            """
            CREATE TABLE notification (
                id binary(16) NOT NULL,
                request_id varchar(64) NOT NULL,
                recipient_id binary(16) NOT NULL,
                channel varchar(20) NOT NULL,
                message varchar(1000) NOT NULL,
                status varchar(20) NOT NULL,
                dispatch_attempts int NOT NULL,
                failure_reason varchar(500),
                claimed_at datetime(6),
                claimed_by varchar(64),
                last_transition_at datetime(6) NOT NULL,
                created_at datetime(6) NOT NULL,
                updated_at datetime(6) NOT NULL,
                PRIMARY KEY (id),
                UNIQUE KEY uk_notification_request_id (request_id),
                KEY idx_notification_status_claimed_at (status, claimed_at)
            ) ENGINE = InnoDB""",
            """
            CREATE TABLE notification_history (
                id bigint NOT NULL AUTO_INCREMENT,
                notification_id binary(16) NOT NULL,
                from_status varchar(20) NOT NULL,
                to_status varchar(20) NOT NULL,
                reason varchar(500),
                created_at datetime(6) NOT NULL,
                PRIMARY KEY (id),
                KEY idx_notification_history_notification_id (notification_id)
            ) ENGINE = InnoDB""",
            """
            CREATE TABLE notification_outbox (
                id binary(16) NOT NULL,
                notification_id binary(16) NOT NULL,
                payload varchar(1000) NOT NULL,
                status varchar(20) NOT NULL,
                created_at datetime(6) NOT NULL,
                published_at datetime(6),
                PRIMARY KEY (id),
                KEY idx_notification_outbox_status_created_at (status, created_at),
                KEY idx_notification_outbox_notification_id (notification_id)
            ) ENGINE = InnoDB""",
        )

        fun seedNotifications(offset: Int, size: Int, status: String): String =
            """
            INSERT INTO notification (id, request_id, recipient_id, channel, message, status, dispatch_attempts,
                last_transition_at, created_at, updated_at)
            WITH RECURSIVE seq (n) AS (SELECT $offset UNION ALL SELECT n + 1 FROM seq WHERE n + 1 < ${offset + size})
            SELECT ${NotificationIds.SQL_EXPRESSION}, CONCAT('request-', n), ${NotificationIds.SQL_EXPRESSION}, 'SLACK',
                REPEAT('m', 200), '$status', 0, NOW(6), NOW(6), NOW(6)
            FROM seq"""

        fun seedOutbox(offset: Int, size: Int): String =
            """
            INSERT INTO notification_outbox (id, notification_id, payload, status, created_at)
            WITH RECURSIVE seq (n) AS (SELECT $offset UNION ALL SELECT n + 1 FROM seq WHERE n + 1 < ${offset + size})
            SELECT ${NotificationIds.SQL_EXPRESSION}, ${NotificationIds.SQL_EXPRESSION}, REPEAT('p', 200), 'PENDING',
                TIMESTAMPADD(MICROSECOND, n, '2026-01-01 00:00:00')
            FROM seq"""
    }
}
