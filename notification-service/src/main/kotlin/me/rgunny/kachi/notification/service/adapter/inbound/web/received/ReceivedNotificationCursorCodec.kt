package me.rgunny.kachi.notification.service.adapter.inbound.web.received

import java.time.DateTimeException
import java.time.Instant
import java.util.Base64
import java.util.UUID
import me.rgunny.kachi.notification.application.port.outbound.notification.model.ReceivedNotificationCursor
import me.rgunny.kachi.notification.domain.NotificationId

/**
 * 다음 페이지를 읽을 위치를 주소에 싣는 문자열로 바꾸는 codec.
 */
object ReceivedNotificationCursorCodec {

    private const val SEPARATOR = '|'
    private const val INVALID_CURSOR = "cursor is invalid"

    fun encode(cursor: ReceivedNotificationCursor): String {
        val value = "${cursor.requestedAt}$SEPARATOR${cursor.notificationId.id}"
        return Base64.getUrlEncoder().withoutPadding().encodeToString(value.toByteArray())
    }

    fun decode(value: String): ReceivedNotificationCursor {
        try {
            val parts = String(Base64.getUrlDecoder().decode(value)).split(SEPARATOR)
            require(parts.size == 2) { INVALID_CURSOR }

            val requestedAt = Instant.parse(parts[0])
            // MongoDB의 날짜로 바꿀 수 없는 시각이면 ArithmeticException
            requestedAt.toEpochMilli()

            return ReceivedNotificationCursor(
                requestedAt = requestedAt,
                notificationId = NotificationId.of(UUID.fromString(parts[1]))
            )
        } catch (exception: DateTimeException) {
            throw IllegalArgumentException(INVALID_CURSOR, exception)
        } catch (exception: ArithmeticException) {
            throw IllegalArgumentException(INVALID_CURSOR, exception)
        } catch (exception: IllegalArgumentException) {
            throw IllegalArgumentException(INVALID_CURSOR, exception)
        }
    }
}
