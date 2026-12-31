package me.rgunny.kachi.notification.service.adapter.inbound.web

import java.time.Instant

/** MongoDB의 날짜로 바꿀 수 없는 시각을 거부하는 함수. */
fun Instant.requireStorable(): Instant {
    try {
        toEpochMilli()
    } catch (exception: ArithmeticException) {
        throw IllegalArgumentException("time is out of range", exception)
    }
    return this
}
