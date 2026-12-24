package me.rgunny.kachi.experiments.notificationdbaccess

import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.LongAdder
import org.slf4j.LoggerFactory

/** 예외 종류별 발생 수. */
class ErrorCounter {

    private val counts = ConcurrentHashMap<String, LongAdder>()

    fun add(error: Throwable) {
        val name = error.javaClass.simpleName
        counts.computeIfAbsent(name) {
            log.warn("first {}", name, error)
            LongAdder()
        }.increment()
    }

    fun toMap(): Map<String, Long> = counts.mapValues { it.value.sum() }.toSortedMap()

    private companion object {
        val log = LoggerFactory.getLogger(ErrorCounter::class.java)
    }
}
