package me.rgunny.kachi.gateway.support

import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.time.ZoneId
import java.time.ZoneOffset
import java.util.concurrent.Semaphore
import java.util.concurrent.TimeUnit

/**
 * 시험이 시각을 정하고, 읽을 때마다 [step]만큼 앞으로 가는 시계.
 */
class MutableClock(
    @Volatile var now: Instant,
    private val step: Duration = Duration.ZERO
) : Clock() {

    private val reads = Semaphore(0)

    override fun instant(): Instant {
        reads.release()
        return now.also { now += step }
    }

    /** 지금까지 읽은 횟수를 지우는 함수. */
    fun clearReads() {
        reads.drainPermits()
    }

    /** 시계를 [count]번 더 읽을 때까지 기다리고 읽었는지 답하는 함수. */
    fun awaitReads(count: Int): Boolean = reads.tryAcquire(count, 10, TimeUnit.SECONDS)

    override fun getZone(): ZoneId = ZoneOffset.UTC

    override fun withZone(zone: ZoneId): Clock = this
}
