package me.rgunny.kachi.gateway.fake

import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.time.ZoneId
import java.time.ZoneOffset

/**
 * 시험이 시각을 정하고, 읽을 때마다 [step]만큼 앞으로 가는 시계.
 */
class MutableClock(
    @Volatile var now: Instant,
    private val step: Duration = Duration.ZERO
) : Clock() {

    override fun instant(): Instant = now.also { now += step }

    override fun getZone(): ZoneId = ZoneOffset.UTC

    override fun withZone(zone: ZoneId): Clock = this
}
