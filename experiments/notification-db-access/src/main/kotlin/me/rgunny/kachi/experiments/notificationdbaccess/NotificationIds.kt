package me.rgunny.kachi.experiments.notificationdbaccess

import java.nio.ByteBuffer

/** 순번으로 만드는 `binary(16)` 알림 id. */
object NotificationIds {

    /** seed SQL이 순번 `n`에서 같은 값을 만드는 식. */
    const val SQL_EXPRESSION = "UNHEX(CONCAT('000000000000700080000000', LPAD(HEX(n), 8, '0')))"

    fun of(sequence: Int): ByteArray =
        ByteBuffer.allocate(16).putLong(0x7000L).putInt(Int.MIN_VALUE).putInt(sequence).array()
}
