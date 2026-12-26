package me.rgunny.kachi.notification.application.port.inbound.admin.model

/**
 * 보내지 못했거나 나갔는지 모르는 채 끝난 알림의 목록 조회 조건.
 */
data class UnresolvedNotificationQuery(
    val batchSize: Int,
) {
    init {
        require(batchSize in 1..500) { "batchSize must be between 1 and 500" }
    }
}
