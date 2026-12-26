package me.rgunny.kachi.experiments.notificationdbaccess

/** 묶음 선점이 가져온 outbox 한 행의 식별자. */
class OutboxEntry(
    val id: ByteArray,
    val notificationId: ByteArray,
)
