package me.rgunny.kachi.notification.application.port.outbound.dlt.model

import java.time.Instant
import me.rgunny.kachi.notification.domain.NotificationDltMessageId

/**
 * 발송 DLT의 메시지 검색에서 마지막으로 읽은 행의 위치.
 */
data class NotificationDltMessageSearchCursor(
    val deadLetteredAt: Instant,
    val messageId: NotificationDltMessageId,
)
