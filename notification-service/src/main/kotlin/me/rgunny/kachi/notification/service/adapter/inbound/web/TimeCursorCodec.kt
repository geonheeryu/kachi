package me.rgunny.kachi.notification.service.adapter.inbound.web

import java.time.DateTimeException
import java.time.Instant
import java.util.Base64
import java.util.UUID

/**
 * 다음 페이지를 읽을 위치를 주소에 싣는 문자열로 바꾸는 codec.
 */
object TimeCursorCodec {

    private const val SEPARATOR = '|'
    private const val INVALID_CURSOR = "cursor is invalid"

    fun encode(cursor: TimeCursor): String {
        val value = "${cursor.at}$SEPARATOR${cursor.id}"
        return Base64.getUrlEncoder().withoutPadding().encodeToString(value.toByteArray())
    }

    fun decode(value: String): TimeCursor {
        try {
            val parts = String(Base64.getUrlDecoder().decode(value)).split(SEPARATOR)
            require(parts.size == 2) { INVALID_CURSOR }

            return TimeCursor(at = Instant.parse(parts[0]).requireStorable(), id = UUID.fromString(parts[1]))
        } catch (exception: DateTimeException) {
            throw IllegalArgumentException(INVALID_CURSOR, exception)
        } catch (exception: IllegalArgumentException) {
            throw IllegalArgumentException(INVALID_CURSOR, exception)
        }
    }
}
