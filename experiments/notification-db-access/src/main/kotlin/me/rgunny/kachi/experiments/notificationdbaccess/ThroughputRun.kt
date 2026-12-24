package me.rgunny.kachi.experiments.notificationdbaccess

import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.cancel
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull

/** 정한 시간 동안 작업을 되풀이하며 지연과 자원을 재는 실행. */
class ThroughputRun(
    private val settings: Settings,
    private val store: NotificationStore,
    private val admin: AdminDatabase,
) {

    fun execute(): Map<String, Any?> {
        val workload = when (settings.scenario) {
            Scenario.DISPATCH, Scenario.HOLD -> DispatchWorkload(store, settings.rows, settings.holdMillis)
            Scenario.BATCH -> BatchWorkload(store, settings.batchSize)
            Scenario.READ -> ReadWorkload(store, settings.rows)
            Scenario.CANCEL -> error("cancel scenario runs in CancelRun")
        }
        val errors = ErrorCounter()
        val exhausted = AtomicBoolean()
        val window = MeasureWindow(settings.warmupSeconds, settings.measureSeconds)
        val recorders = List(settings.concurrency) { WorkerRecorder(window) }

        // 1. 저장소를 부르는 쪽은 모든 방식에서 같다.
        val listenerThreads = Thread.ofPlatform().daemon().name("listener-", 0).factory()
        val callers = when (settings.caller) {
            Caller.COROUTINE -> Dispatchers.Default
            Caller.LISTENER -> Executors.newFixedThreadPool(settings.concurrency, listenerThreads).asCoroutineDispatcher()
        }
        val scope = CoroutineScope(SupervisorJob() + callers)
        val workers = recorders.map { recorder ->
            scope.launch {
                while (window.isOpen()) {
                    try {
                        val worked = when (settings.caller) {
                            Caller.COROUTINE -> workload.executeOnce(recorder)
                            Caller.LISTENER -> runBlocking { workload.executeOnce(recorder) }
                        }
                        if (!worked) {
                            exhausted.compareAndSet(false, window.isOpen())
                            break
                        }
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        errors.add(e)
                    }
                }
            }
        }

        // 2. 예열이 끝난 순간부터 자원을 잰다.
        sleepUntil(window.startNanos)
        val questionsAtStart = admin.findQuestions()
        val meter = UsageMeter()
        while (window.isOpen()) {
            meter.sampleHeap()
            sleepUntil(minOf(window.endNanos, System.nanoTime() + HEAP_SAMPLE_NANOS))
        }
        val usage = meter.stop()
        val questions = admin.findQuestions() - questionsAtStart

        // 3. 진행 중인 작업을 끝까지 기다린 뒤 정합성을 본다.
        val drained = runBlocking { withTimeoutOrNull(DRAIN_TIMEOUT_MILLIS) { workers.joinAll() } != null }
        scope.cancel()
        val consistency = admin.checkConsistency(settings.rows)
        val observed = workload.observedTransitions()
        val errorCounts = errors.toMap()
        val unobserved = observed.mapValues { (name, count) -> (consistency.histories[name] ?: 0) - count }

        val operations = recorders.sumOf { it.operations }
        val notifications = recorders.sumOf { it.notifications }
        val valid = drained && !exhausted.get() && errorCounts.isEmpty() &&
            consistency.violations.isEmpty() && unobserved.values.all { it == 0L }
        return mapOf(
            "status" to if (valid) "ok" else "invalid",
            "drained" to drained,
            "exhausted" to exhausted.get(),
            "operations" to operations,
            "operationsPerSecond" to operations / usage.elapsedSeconds,
            "notificationsPerSecond" to notifications / usage.elapsedSeconds,
            "latencies" to recorders.flatMap { it.latencies.keys }.distinct().associateWith { phase ->
                LatencySamples.summarize(recorders.mapNotNull { it.latencies[phase] })
            },
            "usage" to usage,
            "cpuMicrosPerOperation" to usage.cpuSeconds * 1e6 / operations,
            "allocatedKilobytesPerOperation" to usage.allocatedMegabytes * 1024 / operations,
            "serverQuestionsPerOperation" to questions.toDouble() / operations,
            "errors" to errorCounts,
            "commitsUnseenByCaller" to unobserved,
            "consistency" to consistency,
        )
    }

    private fun sleepUntil(nanos: Long) {
        val remaining = nanos - System.nanoTime()
        if (remaining > 0) {
            Thread.sleep(remaining / 1_000_000, (remaining % 1_000_000).toInt())
        }
    }

    private companion object {
        const val HEAP_SAMPLE_NANOS = 100_000_000L
        const val DRAIN_TIMEOUT_MILLIS = 10_000L
    }
}
