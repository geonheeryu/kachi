package me.rgunny.kachi.experiments.notificationdbaccess

import java.util.concurrent.ThreadLocalRandom

/** 트랜잭션 없이 알림의 상태 하나를 읽는 작업. */
class ReadWorkload(
    private val store: NotificationStore,
    private val rows: Int,
) : Workload {

    override suspend fun executeOnce(recorder: WorkerRecorder): Boolean {
        val notificationId = NotificationIds.of(ThreadLocalRandom.current().nextInt(rows))
        val started = System.nanoTime()
        store.findStatus(notificationId)
        val finishedAt = System.nanoTime()
        recorder.record(finishedAt, 1, mapOf("operation" to finishedAt - started))
        return true
    }

    override fun observedTransitions(): Map<String, Long> = emptyMap()
}
