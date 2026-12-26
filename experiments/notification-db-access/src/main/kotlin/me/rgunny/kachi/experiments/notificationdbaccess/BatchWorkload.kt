package me.rgunny.kachi.experiments.notificationdbaccess

import java.util.concurrent.atomic.LongAdder

/** outbox 묶음 하나를 가져와 확정하는 작업. */
class BatchWorkload(
    private val store: NotificationStore,
    private val batchSize: Int,
) : Workload {

    private val published = LongAdder()

    override suspend fun executeOnce(recorder: WorkerRecorder): Boolean {
        val started = System.nanoTime()
        val size = store.publishPending(batchSize, Timestamps.now())
        val finishedAt = System.nanoTime()
        published.add(size.toLong())
        if (size == 0) {
            return false
        }
        recorder.record(finishedAt, size, mapOf("operation" to finishedAt - started))
        return true
    }

    override fun observedTransitions(): Map<String, Long> = mapOf("REQUESTED>PUBLISHED" to published.sum())
}
