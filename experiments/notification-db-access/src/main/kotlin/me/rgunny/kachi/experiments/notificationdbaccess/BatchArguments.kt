package me.rgunny.kachi.experiments.notificationdbaccess

import java.time.LocalDateTime

/** 묶음 확정 SQL 셋의 bind 값 목록. */
object BatchArguments {

    fun outbox(entries: List<OutboxEntry>, now: LocalDateTime): Array<Any> =
        arrayOf(now, *entries.map { it.id }.toTypedArray())

    fun notifications(entries: List<OutboxEntry>, now: LocalDateTime): Array<Any> =
        arrayOf(now, now, *entries.map { it.notificationId }.toTypedArray())

    fun histories(entries: List<OutboxEntry>, now: LocalDateTime): Array<Any> =
        entries.flatMap { listOf<Any>(it.notificationId, "REQUESTED", "PUBLISHED", now) }.toTypedArray()
}
