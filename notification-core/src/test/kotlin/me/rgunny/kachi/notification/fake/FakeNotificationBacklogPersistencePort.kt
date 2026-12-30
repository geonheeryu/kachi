package me.rgunny.kachi.notification.fake

import java.time.Instant
import me.rgunny.kachi.notification.application.port.outbound.notification.NotificationBacklogPersistencePort
import me.rgunny.kachi.notification.domain.NotificationStatus

/** 상태마다 정해 둔 전이 시각과 다시 보냈는지를 돌려주는 알림 대기 현황 조회 포트. */
class FakeNotificationBacklogPersistencePort : NotificationBacklogPersistencePort {

    private val transitionAts = mutableListOf<Pair<NotificationStatus, Instant>>()
    private val resentCounts = mutableMapOf<NotificationStatus, Long>()

    fun put(status: NotificationStatus, transitionAt: Instant, resent: Boolean = false) {
        transitionAts += status to transitionAt
        if (resent) {
            resentCounts.merge(status, 1, Long::plus)
        }
    }

    override suspend fun countByStatus(status: NotificationStatus): Long {
        return transitionAts.count { it.first == status }.toLong()
    }

    override suspend fun countNotResent(status: NotificationStatus): Long {
        return countByStatus(status) - (resentCounts[status] ?: 0)
    }

    override suspend fun findOldestTransitionAt(status: NotificationStatus): Instant? {
        return transitionAts.filter { it.first == status }.minOfOrNull { it.second }
    }
}
