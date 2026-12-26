package me.rgunny.kachi.notification.service.support

import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.time.ZoneId
import java.time.ZoneOffset

/** 테스트가 시각을 앞으로 옮기는 clock. */
class MutableClock(
    private var current: Instant,
) : Clock() {

    fun advance(duration: Duration) {
        current = current.plus(duration)
    }

    override fun instant(): Instant {
        return current
    }

    override fun getZone(): ZoneId {
        return ZoneOffset.UTC
    }

    override fun withZone(zone: ZoneId): Clock {
        return this
    }
}
