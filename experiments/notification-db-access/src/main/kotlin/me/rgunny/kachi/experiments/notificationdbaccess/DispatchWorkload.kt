package me.rgunny.kachi.experiments.notificationdbaccess

import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.LongAdder
import kotlinx.coroutines.delay

/** 알림 하나를 선점하고 확정하는 작업. */
class DispatchWorkload(
    private val store: NotificationStore,
    private val rows: Int,
    private val holdMillis: Long,
) : Workload {

    private val nextSequence = AtomicInteger()
    private val claims = LongAdder()
    private val completions = LongAdder()

    override suspend fun executeOnce(recorder: WorkerRecorder): Boolean {
        val sequence = nextSequence.getAndIncrement()
        if (sequence >= rows) {
            return false
        }
        val notificationId = NotificationIds.of(sequence)

        val claimStarted = System.nanoTime()
        val claimedAt = Timestamps.now()
        check(store.claim(notificationId, claimedAt)) { "claim lost" }
        claims.increment()
        val claimNanos = System.nanoTime() - claimStarted

        if (holdMillis > 0) {
            delay(holdMillis)
        }

        val completeStarted = System.nanoTime()
        check(store.complete(notificationId, claimedAt, Timestamps.now())) { "complete lost" }
        completions.increment()
        val finishedAt = System.nanoTime()
        val completeNanos = finishedAt - completeStarted

        recorder.record(
            finishedAt = finishedAt,
            affected = 1,
            durations = mapOf(
                "claim" to claimNanos,
                "complete" to completeNanos,
                "operation" to claimNanos + completeNanos,
            ),
        )
        return true
    }

    override fun observedTransitions(): Map<String, Long> = mapOf(
        "PUBLISHED>PROCESSING" to claims.sum(),
        "PROCESSING>SENT" to completions.sum(),
    )
}
