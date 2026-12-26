package me.rgunny.kachi.experiments.notificationdbaccess

import com.zaxxer.hikari.HikariConfig
import com.zaxxer.hikari.HikariDataSource
import java.time.LocalDateTime
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import kotlinx.coroutines.ExecutorCoroutineDispatcher
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.jdbc.datasource.DataSourceTransactionManager
import org.springframework.transaction.TransactionDefinition
import org.springframework.transaction.support.TransactionTemplate

/**
 * blocking JDBC 호출을 전용 dispatcher로 옮겨 실행하는 저장소.
 *
 * 취소는 진행 중인 blocking 호출을 끊지 못하므로 취소된 트랜잭션도 commit까지 간다.
 */
class JdbcNotificationStore(
    target: DatabaseTarget,
    settings: Settings,
    private val dispatcher: ExecutorCoroutineDispatcher,
) : NotificationStore {

    private val connections = settings.connections
    private val dataSource = HikariDataSource(
        HikariConfig().apply {
            jdbcUrl = target.jdbcUrl
            username = target.user
            password = target.password
            maximumPoolSize = settings.connections
            minimumIdle = settings.connections
            connectionTimeout = settings.acquireTimeoutMillis
            isAutoCommit = settings.hikariAutoCommit
            initializationFailTimeout = NotificationStore.STARTUP_TIMEOUT_MILLIS
        },
    )
    private val jdbc = JdbcTemplate(dataSource)
    private val transactionManager = DataSourceTransactionManager(dataSource)
    private val transaction = TransactionTemplate(transactionManager)
    private val newTransaction = TransactionTemplate(transactionManager).apply {
        propagationBehavior = TransactionDefinition.PROPAGATION_REQUIRES_NEW
    }

    override suspend fun claim(notificationId: ByteArray, now: LocalDateTime): Boolean = inTransaction {
        val claimed = jdbc.update(Sql.CLAIM, now, now, now, Sql.WORKER_ID, notificationId) == 1
        if (claimed) {
            jdbc.update(Sql.INSERT_HISTORY, notificationId, "PUBLISHED", "PROCESSING", now)
        }
        claimed
    }

    override suspend fun complete(
        notificationId: ByteArray,
        claimedAt: LocalDateTime,
        now: LocalDateTime,
    ): Boolean = inTransaction {
        val completed = jdbc.update(Sql.COMPLETE, now, now, notificationId, claimedAt, Sql.WORKER_ID) == 1
        if (completed) {
            jdbc.update(Sql.INSERT_HISTORY, notificationId, "PROCESSING", "SENT", now)
        }
        completed
    }

    override suspend fun publishPending(batchSize: Int, now: LocalDateTime): Int = inTransaction {
        val entries = jdbc.query(
            Sql.SELECT_PENDING,
            { row, _ -> OutboxEntry(row.getBytes(1), row.getBytes(2)) },
            batchSize,
        )
        if (entries.isNotEmpty()) {
            jdbc.update(Sql.publishOutbox(entries.size), *BatchArguments.outbox(entries, now))
            jdbc.update(Sql.publishNotifications(entries.size), *BatchArguments.notifications(entries, now))
            jdbc.update(Sql.insertHistories(entries.size), *BatchArguments.histories(entries, now))
        }
        entries.size
    }

    override suspend fun findStatus(notificationId: ByteArray): String = withContext(dispatcher) {
        jdbc.queryForObject(Sql.SELECT_STATUS, String::class.java, notificationId)!!
    }

    override suspend fun runMultiStatement(notificationId: ByteArray, now: LocalDateTime) = inTransaction {
        jdbc.queryForObject(Sql.SELECT_STATUS, String::class.java, notificationId)
        jdbc.queryForObject(Sql.SELECT_OUTBOX_STATUS, Long::class.java, notificationId)
        repeat(Sql.HISTORIES_PER_MULTI) {
            jdbc.update(Sql.INSERT_HISTORY, notificationId, "MULTI", "MULTI", now)
        }
    }

    override suspend fun auditOnFailure(
        notificationId: ByteArray,
        sleepSeconds: Double,
        now: LocalDateTime,
    ) = inTransaction {
        try {
            selectWithSleep(notificationId, sleepSeconds)
        } catch (e: Exception) {
            newTransaction.executeWithoutResult {
                jdbc.update(Sql.INSERT_HISTORY, notificationId, "AUDIT", "AUDIT", now)
            }
            throw e
        }
    }

    override suspend fun occupyConnection(notificationId: ByteArray, sleepSeconds: Double) = inTransaction {
        selectWithSleep(notificationId, sleepSeconds)
    }

    override suspend fun describeSession(): String = inTransaction {
        jdbc.queryForObject(Sql.SELECT_SESSION, String::class.java)!!
    }

    override suspend fun findResponseThreads(): Set<String> {
        val threads = ConcurrentHashMap.newKeySet<String>()
        coroutineScope {
            List(connections) {
                async {
                    inTransaction {
                        selectWithSleep(NotificationIds.of(0), NotificationStore.RESPONSE_THREAD_SLEEP_SECONDS)
                        threads.add(Thread.currentThread().toString())
                    }
                }
            }.awaitAll()
        }
        return threads
    }

    override fun poolState(): PoolState = dataSource.hikariPoolMXBean.let { pool ->
        PoolState(
            total = pool.totalConnections,
            acquired = pool.activeConnections,
            idle = pool.idleConnections,
            pending = pool.threadsAwaitingConnection,
        )
    }

    override fun close(timeoutSeconds: Long): Boolean {
        dataSource.close()
        dispatcher.close()
        return true
    }

    private suspend fun <T> inTransaction(block: () -> T): T = withContext(dispatcher) {
        @Suppress("UNCHECKED_CAST")
        transaction.execute { block() } as T
    }

    private fun selectWithSleep(notificationId: ByteArray, sleepSeconds: Double) {
        jdbc.query(Sql.SELECT_WITH_SLEEP, { row, _ -> row.getString(2) }, sleepSeconds, notificationId)
    }

    companion object {

        fun onPlatformThreads(target: DatabaseTarget, settings: Settings): JdbcNotificationStore {
            val threads = Thread.ofPlatform().name("jdbc-", 0).daemon().factory()
            val executor = Executors.newFixedThreadPool(settings.connections, threads)
            return JdbcNotificationStore(target, settings, executor.asCoroutineDispatcher())
        }

        fun onVirtualThreads(target: DatabaseTarget, settings: Settings): JdbcNotificationStore {
            val executor = Executors.newVirtualThreadPerTaskExecutor()
            return JdbcNotificationStore(target, settings, executor.asCoroutineDispatcher())
        }
    }
}
