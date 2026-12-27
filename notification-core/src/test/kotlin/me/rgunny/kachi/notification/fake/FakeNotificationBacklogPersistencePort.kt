package me.rgunny.kachi.notification.fake

import java.time.Instant
import me.rgunny.kachi.notification.application.port.outbound.notification.NotificationBacklogPersistencePort
import me.rgunny.kachi.notification.domain.NotificationStatus

/** 상태마다 정해 둔 변경 시각을 돌려주는 알림 대기 현황 조회 포트. */
class FakeNotificationBacklogPersistencePort : NotificationBacklogPersistencePort {

    private val updatedAts = mutableListOf<Pair<NotificationStatus, Instant>>()

    fun put(status: NotificationStatus, updatedAt: Instant) {
        updatedAts += status to updatedAt
    }

    override suspend fun countByStatus(status: NotificationStatus): Long {
        return updatedAts.count { it.first == status }.toLong()
    }

    override suspend fun findOldestUpdatedAt(status: NotificationStatus): Instant? {
        return updatedAts.filter { it.first == status }.minOfOrNull { it.second }
    }
}
