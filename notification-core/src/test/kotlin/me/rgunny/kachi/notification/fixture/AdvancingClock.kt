package me.rgunny.kachi.notification.fixture

import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.time.ZoneId
import java.time.ZoneOffset

/**
 * 읽을 때마다 [step]만큼 전진하는 테스트용 clock. 첫 값은 [start]다.
 */
class AdvancingClock(
    start: Instant = NotificationTestFixture.NOW,
    private val step: Duration = Duration.ofSeconds(1),
    private val zone: ZoneId = ZoneOffset.UTC,
) : Clock() {
    private var next: Instant = start

    override fun getZone(): ZoneId = zone

    override fun withZone(zone: ZoneId): Clock = AdvancingClock(next, step, zone)

    override fun instant(): Instant {
        val current = next
        next = next.plus(step)
        return current
    }
}
