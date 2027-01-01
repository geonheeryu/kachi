package me.rgunny.kachi.notification.service.adapter.inbound.web.admin.response

/**
 * 고른 알림 하나를 다시 보낸 결과의 종류.
 */
enum class ResendOutcomeType {
    ACCEPTED,
    NOT_FOUND,
    COUNT_MISMATCH,
    UNKNOWN,
    NOT_ATTEMPTED,
}
