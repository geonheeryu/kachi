package me.rgunny.kachi.experiments.notificationdbaccess

/** 부하 코루틴 하나가 남기는 지연 표본과 처리 건수. */
class WorkerRecorder(private val window: MeasureWindow) {

    val latencies = sortedMapOf<String, LatencySamples>()

    /** 측정 구간 안에 끝난 작업 수. */
    var operations = 0L
        private set

    /** 측정 구간 안에 끝난 작업이 바꾼 알림 수. */
    var notifications = 0L
        private set

    fun record(finishedAt: Long, affected: Int, durations: Map<String, Long>) {
        if (!window.contains(finishedAt)) {
            return
        }
        operations++
        notifications += affected
        durations.forEach { (phase, nanos) -> latencies.getOrPut(phase, ::LatencySamples).add(nanos) }
    }
}
