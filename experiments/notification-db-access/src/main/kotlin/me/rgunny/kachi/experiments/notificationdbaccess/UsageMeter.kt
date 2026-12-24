package me.rgunny.kachi.experiments.notificationdbaccess

import com.sun.management.OperatingSystemMXBean
import java.lang.management.ManagementFactory
import java.util.concurrent.TimeUnit
import kotlin.math.max

/** 생성부터 [stop]까지의 프로세스 자원 사용량을 재는 계측기. */
class UsageMeter {

    private val startedAt: Long
    private val cpuAtStart: Long
    private val allocatedAtStart: Long
    private val gcCountAtStart: Long
    private val gcMillisAtStart: Long
    private var peakHeapBytes = 0L

    init {
        THREADS.resetPeakThreadCount()
        allocatedAtStart = THREADS.totalThreadAllocatedBytes
        gcCountAtStart = COLLECTORS.sumOf { it.collectionCount }
        gcMillisAtStart = COLLECTORS.sumOf { it.collectionTime }
        cpuAtStart = SYSTEM.processCpuTime
        startedAt = System.nanoTime()
    }

    fun sampleHeap() {
        peakHeapBytes = max(peakHeapBytes, MEMORY.heapMemoryUsage.used)
    }

    fun stop(): ProcessUsage {
        val elapsed = System.nanoTime() - startedAt
        val cpu = SYSTEM.processCpuTime - cpuAtStart
        sampleHeap()
        return ProcessUsage(
            elapsedSeconds = elapsed / 1e9,
            cpuSeconds = cpu / 1e9,
            peakPlatformThreads = THREADS.peakThreadCount,
            peakHeapMegabytes = peakHeapBytes / MEGABYTE,
            allocatedMegabytes = (THREADS.totalThreadAllocatedBytes - allocatedAtStart) / MEGABYTE,
            gcCount = COLLECTORS.sumOf { it.collectionCount } - gcCountAtStart,
            gcMillis = COLLECTORS.sumOf { it.collectionTime } - gcMillisAtStart,
        )
    }

    companion object {

        private const val MEGABYTE = 1024.0 * 1024.0

        private val SYSTEM = ManagementFactory.getOperatingSystemMXBean() as OperatingSystemMXBean
        private val THREADS = ManagementFactory.getThreadMXBean() as com.sun.management.ThreadMXBean
        private val MEMORY = ManagementFactory.getMemoryMXBean()
        private val COLLECTORS = ManagementFactory.getGarbageCollectorMXBeans()

        /** 풀을 연 채 full GC를 한 뒤의 heap 사용량을 읽는 함수. */
        fun findLiveHeapMegabytes(): Double {
            System.gc()
            return MEMORY.heapMemoryUsage.used / MEGABYTE
        }

        /** heap 밖의 메모리까지 든 프로세스의 RSS를 읽는 함수. */
        fun findResidentMegabytes(): Double {
            val process = ProcessBuilder("ps", "-o", "rss=", "-p", ProcessHandle.current().pid().toString()).start()
            val kilobytes = process.inputStream.bufferedReader().readText().trim().toDouble()
            process.waitFor(5, TimeUnit.SECONDS)
            return kilobytes / 1024.0
        }

        fun findLoadAverage(): Double = SYSTEM.systemLoadAverage
    }
}
