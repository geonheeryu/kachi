package me.rgunny.kachi.notification.application.port.outbound.notification

import java.time.Instant
import me.rgunny.kachi.notification.domain.NotificationStatus

/** 상태마다 알림의 수와 머문 시각을 읽는 저장소 포트. */
interface NotificationBacklogPersistencePort {

    suspend fun countByStatus(status: NotificationStatus): Long

    /** 한 상태의 알림 가운데 가장 이른 변경 시각(그런 알림이 없으면 null)을 찾는 함수. */
    suspend fun findOldestUpdatedAt(status: NotificationStatus): Instant?
}
