package me.rgunny.kachi.notification.service.adapter.inbound.web

import java.time.Instant
import java.util.UUID

/**
 * 최근 순 목록에서 마지막으로 읽은 항목의 시각과 식별자.
 */
data class TimeCursor(
    val at: Instant,
    val id: UUID,
)
