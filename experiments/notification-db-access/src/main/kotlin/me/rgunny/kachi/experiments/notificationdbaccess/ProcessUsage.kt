package me.rgunny.kachi.experiments.notificationdbaccess

/** 측정 구간의 프로세스 자원 사용량. */
data class ProcessUsage(
    val elapsedSeconds: Double,
    val cpuSeconds: Double,
    /** virtual thread를 뺀 Java 스레드의 최대 수. */
    val peakPlatformThreads: Int,
    /** 수거 전 garbage가 들어 있는 heap 사용량 표본의 최댓값. */
    val peakHeapMegabytes: Double,
    val allocatedMegabytes: Double,
    val gcCount: Long,
    val gcMillis: Long,
)
