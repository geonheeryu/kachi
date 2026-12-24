package me.rgunny.kachi.experiments.notificationdbaccess

import io.asyncer.r2dbc.mysql.MySqlConnectionConfiguration
import io.asyncer.r2dbc.mysql.MySqlConnectionFactory
import io.asyncer.r2dbc.mysql.constant.SslMode
import io.r2dbc.pool.ConnectionPool
import io.r2dbc.pool.ConnectionPoolConfiguration
import java.time.Duration
import java.time.LocalDateTime
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.reactor.awaitSingle
import kotlinx.coroutines.withContext
import org.springframework.r2dbc.connection.R2dbcTransactionManager
import org.springframework.r2dbc.core.DatabaseClient
import org.springframework.r2dbc.core.awaitRowsUpdated
import org.springframework.r2dbc.core.awaitSingle
import org.springframework.transaction.TransactionDefinition
import org.springframework.transaction.reactive.TransactionalOperator
import org.springframework.transaction.reactive.executeAndAwait
import org.springframework.transaction.support.DefaultTransactionDefinition

/** r2dbc-pool과 `TransactionalOperator`를 코루틴에서 쓰는 저장소. */
class R2dbcNotificationStore(
    target: DatabaseTarget,
    settings: Settings,
) : NotificationStore {

    private val connections = settings.connections
    private val pool = ConnectionPool(
        ConnectionPoolConfiguration.builder(MySqlConnectionFactory.from(connectionConfiguration(target)))
            .initialSize(settings.connections)
            .minIdle(settings.connections)
            .maxSize(settings.connections)
            .maxAcquireTime(Duration.ofMillis(settings.acquireTimeoutMillis.takeIf { it > 0 } ?: NO_TIMEOUT_MILLIS))
            .build(),
    ).also { it.warmup().block(Duration.ofMillis(NotificationStore.STARTUP_TIMEOUT_MILLIS)) }
    private val client = DatabaseClient.create(pool)
    private val transactionManager = R2dbcTransactionManager(pool)
    private val transaction = TransactionalOperator.create(transactionManager)
    private val newTransaction = TransactionalOperator.create(
        transactionManager,
        DefaultTransactionDefinition(TransactionDefinition.PROPAGATION_REQUIRES_NEW),
    )

    override suspend fun claim(notificationId: ByteArray, now: LocalDateTime): Boolean = transaction.executeAndAwait {
        val claimed = update(Sql.CLAIM, now, now, now, Sql.WORKER_ID, notificationId) == 1L
        if (claimed) {
            update(Sql.INSERT_HISTORY, notificationId, "PUBLISHED", "PROCESSING", now)
        }
        claimed
    }

    override suspend fun complete(
        notificationId: ByteArray,
        claimedAt: LocalDateTime,
        now: LocalDateTime,
    ): Boolean = transaction.executeAndAwait {
        val completed = update(Sql.COMPLETE, now, now, notificationId, claimedAt, Sql.WORKER_ID) == 1L
        if (completed) {
            update(Sql.INSERT_HISTORY, notificationId, "PROCESSING", "SENT", now)
        }
        completed
    }

    override suspend fun publishPending(batchSize: Int, now: LocalDateTime): Int = transaction.executeAndAwait {
        val entries = statement(Sql.SELECT_PENDING, batchSize)
            .map { row, _ -> OutboxEntry(row.get(0, ByteArray::class.java)!!, row.get(1, ByteArray::class.java)!!) }
            .all()
            .collectList()
            .awaitSingle()
        if (entries.isNotEmpty()) {
            update(Sql.publishOutbox(entries.size), *BatchArguments.outbox(entries, now))
            update(Sql.publishNotifications(entries.size), *BatchArguments.notifications(entries, now))
            update(Sql.insertHistories(entries.size), *BatchArguments.histories(entries, now))
        }
        entries.size
    }

    override suspend fun findStatus(notificationId: ByteArray): String =
        statement(Sql.SELECT_STATUS, notificationId)
            .map { row, _ -> row.get(0, String::class.java)!! }
            .awaitSingle()

    override suspend fun runMultiStatement(notificationId: ByteArray, now: LocalDateTime) {
        transaction.executeAndAwait {
            findStatus(notificationId)
            statement(Sql.SELECT_OUTBOX_STATUS, notificationId)
                .map { row, _ -> row.get(0, Long::class.javaObjectType)!! }
                .awaitSingle()
            repeat(Sql.HISTORIES_PER_MULTI) {
                update(Sql.INSERT_HISTORY, notificationId, "MULTI", "MULTI", now)
            }
        }
    }

    override suspend fun auditOnFailure(notificationId: ByteArray, sleepSeconds: Double, now: LocalDateTime) {
        transaction.executeAndAwait {
            try {
                selectWithSleep(notificationId, sleepSeconds)
            } catch (e: Exception) {
                withContext(NonCancellable) {
                    newTransaction.executeAndAwait {
                        update(Sql.INSERT_HISTORY, notificationId, "AUDIT", "AUDIT", now)
                    }
                }
                throw e
            }
        }
    }

    override suspend fun occupyConnection(notificationId: ByteArray, sleepSeconds: Double) {
        transaction.executeAndAwait { selectWithSleep(notificationId, sleepSeconds) }
    }

    override suspend fun describeSession(): String = transaction.executeAndAwait {
        statement(Sql.SELECT_SESSION).map { row, _ -> row.get(0, String::class.java)!! }.awaitSingle()
    }

    override suspend fun findResponseThreads(): Set<String> {
        val threads = ConcurrentHashMap.newKeySet<String>()
        coroutineScope {
            List(connections) {
                async {
                    transaction.executeAndAwait {
                        statement(
                            Sql.SELECT_WITH_SLEEP,
                            NotificationStore.RESPONSE_THREAD_SLEEP_SECONDS,
                            NotificationIds.of(0),
                        ).map { _, _ -> threads.add(Thread.currentThread().name) }.awaitSingle()
                    }
                }
            }.awaitAll()
        }
        return threads
    }

    override fun poolState(): PoolState = pool.metrics.orElseThrow().let { metrics ->
        PoolState(
            total = metrics.allocatedSize(),
            acquired = metrics.acquiredSize(),
            idle = metrics.idleSize(),
            pending = metrics.pendingAcquireSize(),
        )
    }

    override fun close(timeoutSeconds: Long): Boolean = try {
        pool.disposeLater().block(Duration.ofSeconds(timeoutSeconds))
        true
    } catch (_: IllegalStateException) {
        false
    }

    private suspend fun update(sql: String, vararg arguments: Any): Long =
        statement(sql, *arguments).fetch().awaitRowsUpdated()

    private suspend fun selectWithSleep(notificationId: ByteArray, sleepSeconds: Double) {
        statement(Sql.SELECT_WITH_SLEEP, sleepSeconds, notificationId)
            .map { row, _ -> row.get(1, String::class.java)!! }
            .awaitSingle()
    }

    private fun statement(sql: String, vararg arguments: Any): DatabaseClient.GenericExecuteSpec =
        arguments.foldIndexed(client.sql(sql)) { index, spec, value -> spec.bind(index, value) }

    private companion object {

        /** r2dbc-pool이 제한 없음으로 읽는 음수 값. */
        const val NO_TIMEOUT_MILLIS = -1L

        fun connectionConfiguration(target: DatabaseTarget): MySqlConnectionConfiguration =
            MySqlConnectionConfiguration.builder()
                .host(target.host)
                .port(target.port)
                .user(target.user)
                .password(target.password)
                .database(target.database)
                .sslMode(SslMode.DISABLED)
                .tcpNoDelay(true)
                .build()
    }
}
