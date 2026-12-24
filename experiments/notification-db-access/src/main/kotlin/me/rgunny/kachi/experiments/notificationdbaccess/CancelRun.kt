package me.rgunny.kachi.experiments.notificationdbaccess

import java.util.concurrent.Executors
import java.util.concurrent.ScheduledExecutorService
import java.util.concurrent.ThreadLocalRandom
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.atomic.LongAdder
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.cancel
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import reactor.core.publisher.Hooks

/** 작업을 무작위 시점에 취소하기를 되풀이한 뒤 커넥션과 트랜잭션이 돌아왔는지 보는 실행. */
class CancelRun(
    private val settings: Settings,
    private val store: NotificationStore,
    private val admin: AdminDatabase,
) {

    private val kind = settings.cancelKind!!
    private val usableRows = settings.rows - RESERVED_ROWS
    private val nextSequence = AtomicInteger()
    private val exhausted = AtomicBoolean()
    private val requested = LongAdder()
    private val cancelled = LongAdder()
    private val finishedBeforeCancel = LongAdder()
    private val claims = LongAdder()
    private val completions = LongAdder()
    private val multis = LongAdder()

    fun execute(): Map<String, Any?> {
        val errors = ErrorCounter()
        val droppedErrors = ErrorCounter()
        Hooks.onErrorDropped(droppedErrors::add)

        val window = MeasureWindow(settings.warmupSeconds, settings.measureSeconds)
        val recorders = List(settings.concurrency) { WorkerRecorder(window) }
        val canceller = Executors.newScheduledThreadPool(CANCELLER_THREADS, Thread.ofPlatform().daemon().name("canceller-", 0).factory())
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

        // 1. 작업을 시작하고 다른 스레드에서 무작위 시점에 취소하기를 되풀이한다.
        val meter = UsageMeter()
        val workers = recorders.map { recorder ->
            scope.launch {
                while (window.isOpen()) {
                    val sequence = nextSequence.getAndIncrement()
                    if (!kind.repeatable && sequence >= usableRows) {
                        exhausted.set(true)
                        break
                    }
                    cancelOnce(sequence % usableRows, scope, canceller, recorder, errors)
                }
            }
        }
        val drained = runBlocking {
            val loadMillis = (settings.warmupSeconds + settings.measureSeconds) * 1_000L
            withTimeoutOrNull(loadMillis + DRAIN_TIMEOUT_MILLIS) { workers.joinAll() } != null
        }
        val usage = meter.stop()

        // 2. rollback과 반환이 뒤에서 끝날 시간을 준 뒤 돌아오지 않은 것을 센다.
        val settleMillis = awaitPoolSettled()
        val poolAfterCancel = store.poolState()
        val openInnodb = admin.countOpenInnodbTransactions()
        val activeTransactions = admin.countActiveTransactions()

        // 3. 모든 커넥션을 동시에 쓰는 정상 트랜잭션이 끝나는지 본다.
        val probe = probe(scope)
        val poolAfterProbe = store.poolState()
        scope.cancel()
        canceller.shutdownNow()

        val consistency = admin.checkConsistency(settings.rows)
        val histories = consistency.histories
        val unobserved = mapOf(
            "PUBLISHED>PROCESSING" to (histories["PUBLISHED>PROCESSING"] ?: 0) - claims.sum(),
            "PROCESSING>SENT" to (histories["PROCESSING>SENT"] ?: 0) - completions.sum(),
            "MULTI>MULTI" to (histories["MULTI>MULTI"] ?: 0) / Sql.HISTORIES_PER_MULTI - multis.sum(),
        )
        val leaked = poolAfterCancel.acquired + poolAfterCancel.stranded
        val clean = drained && leaked == 0 && openInnodb == 0L && activeTransactions == 0L &&
            probe["completed"] == settings.connections && errors.toMap().isEmpty() && consistency.violations.isEmpty()
        return mapOf(
            "status" to when {
                !clean -> "symptom"
                exhausted.get() || cancelled.sum() == 0L -> "invalid"
                else -> "ok"
            },
            "drained" to drained,
            "exhausted" to exhausted.get(),
            "cancelRequested" to requested.sum(),
            "cancelled" to cancelled.sum(),
            "finishedBeforeCancel" to finishedBeforeCancel.sum(),
            "latencies" to mapOf(
                "cancelToFinish" to LatencySamples.summarize(recorders.mapNotNull { it.latencies["cancelToFinish"] }),
            ),
            "settleMillis" to settleMillis,
            "poolAfterCancel" to poolAfterCancel,
            "leakedConnections" to leaked,
            "poolAfterProbe" to poolAfterProbe,
            "openInnodbTransactions" to openInnodb,
            "activeTransactions" to activeTransactions,
            "probe" to probe,
            "usage" to usage,
            "errors" to errors.toMap(),
            "droppedErrors" to droppedErrors.toMap(),
            "commitsUnseenByCaller" to unobserved,
            "consistency" to consistency,
        )
    }

    private suspend fun cancelOnce(
        sequence: Int,
        scope: CoroutineScope,
        canceller: ScheduledExecutorService,
        recorder: WorkerRecorder,
        errors: ErrorCounter,
    ) {
        val cancelledAt = AtomicLong(NOT_CANCELLED)
        val finished = CompletableDeferred<Long>()

        val victim = scope.launch {
            try {
                runVictim(sequence)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                errors.add(e)
            }
        }
        victim.invokeOnCompletion { finished.complete(System.nanoTime()) }
        val delayNanos = ThreadLocalRandom.current().nextLong(settings.cancelWindowMicros * 1_000)
        val cancellation = canceller.schedule(
            {
                cancelledAt.set(System.nanoTime())
                victim.cancel()
            },
            delayNanos,
            TimeUnit.NANOSECONDS,
        )

        val finishedAt = finished.await()
        requested.increment()
        if (victim.isCancelled) {
            cancelled.increment()
            recorder.record(finishedAt, 1, mapOf("cancelToFinish" to finishedAt - cancelledAt.get()))
        } else {
            finishedBeforeCancel.increment()
            cancellation.cancel(false)
        }
    }

    private suspend fun runVictim(sequence: Int) {
        val notificationId = NotificationIds.of(sequence)
        when (kind) {
            CancelKind.QUERY -> store.findStatus(notificationId)
            CancelKind.DISPATCH -> {
                val claimedAt = Timestamps.now()
                check(store.claim(notificationId, claimedAt)) { "claim lost" }
                claims.increment()
                check(store.complete(notificationId, claimedAt, Timestamps.now())) { "complete lost" }
                completions.increment()
            }
            CancelKind.MULTI -> {
                store.runMultiStatement(notificationId, Timestamps.now())
                multis.increment()
            }
            CancelKind.NESTED -> store.auditOnFailure(notificationId, NESTED_SLEEP_SECONDS, Timestamps.now())
        }
    }

    private fun awaitPoolSettled(): Long {
        val started = System.nanoTime()
        val deadline = started + SETTLE_TIMEOUT_MILLIS * 1_000_000
        while (store.poolState().let { it.acquired + it.stranded } > 0 && System.nanoTime() < deadline) {
            Thread.sleep(10)
        }
        return (System.nanoTime() - started) / 1_000_000
    }

    private fun probe(scope: CoroutineScope): Map<String, Any> = runBlocking {
        val started = System.nanoTime()
        val probeErrors = ErrorCounter()
        val completed = List(settings.connections) { index ->
            scope.async {
                try {
                    withTimeoutOrNull(PROBE_TIMEOUT_MILLIS) {
                        store.occupyConnection(NotificationIds.of(settings.rows - 1 - index), PROBE_SLEEP_SECONDS)
                        true
                    } ?: false
                } catch (e: Exception) {
                    probeErrors.add(e)
                    false
                }
            }
        }.awaitAll().count { it }
        mapOf(
            "completed" to completed,
            "expected" to settings.connections,
            "millis" to (System.nanoTime() - started) / 1_000_000,
            "errors" to probeErrors.toMap(),
        )
    }

    companion object {
        /** 확인 쿼리가 쓰도록 취소 작업에서 빼 둔 행 수. */
        const val RESERVED_ROWS = 1_000

        private const val NOT_CANCELLED = 0L
        private const val CANCELLER_THREADS = 4
        private const val DRAIN_TIMEOUT_MILLIS = 5_000L
        private const val SETTLE_TIMEOUT_MILLIS = 5_000L
        private const val PROBE_TIMEOUT_MILLIS = 5_000L
        private const val PROBE_SLEEP_SECONDS = 0.2
        private const val NESTED_SLEEP_SECONDS = 0.05
    }
}
