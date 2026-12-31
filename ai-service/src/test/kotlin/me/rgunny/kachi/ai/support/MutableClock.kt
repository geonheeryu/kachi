package me.rgunny.kachi.ai.support

import me.rgunny.kachi.ai.fixture.AiTestFixture
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.time.ZoneId
import java.time.ZoneOffset

/**
 * 테스트가 시간을 원하는 만큼 진행시킬 수 있는 clock.
 */
class MutableClock(
    private var current: Instant = AiTestFixture.NOW,
    private val zone: ZoneId = ZoneOffset.UTC
) : Clock() {

    override fun getZone(): ZoneId = zone

    override fun withZone(zone: ZoneId): Clock = MutableClock(current, zone)

    override fun instant(): Instant = current

    fun advance(duration: Duration) {
        current = current.plus(duration)
    }
}
