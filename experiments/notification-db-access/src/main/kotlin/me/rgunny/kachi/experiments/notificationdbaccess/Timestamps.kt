package me.rgunny.kachi.experiments.notificationdbaccess

import java.time.LocalDateTime
import java.time.ZoneOffset
import java.time.temporal.ChronoUnit

/** `datetime(6)`에 그대로 들어가는 UTC 시각. */
object Timestamps {

    fun now(): LocalDateTime = LocalDateTime.now(ZoneOffset.UTC).truncatedTo(ChronoUnit.MICROS)
}
