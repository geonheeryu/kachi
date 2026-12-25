package me.rgunny.kachi.notification.support

import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.time.ZoneId
import java.time.ZoneOffset
import me.rgunny.kachi.notification.fixture.NotificationTestFixture

/**
 * 읽을 때마다 [step]만큼 전진하는 테스트용 clock.
 *
 * 처음 읽는 값은 [start]다.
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
