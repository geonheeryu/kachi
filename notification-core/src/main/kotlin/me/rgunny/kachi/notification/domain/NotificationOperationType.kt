package me.rgunny.kachi.notification.domain

/**
 * 관리자가 알림에 하는 조작의 종류.
 */
enum class NotificationOperationType {
    /** 원래 알림과 같은 내용의 새 알림을 접수하는 조작. */
    RESEND,

    /** 발행에 실패해 끝난 outbox를 다시 발행할 상태로 되돌리는 조작. */
    OUTBOX_RECOVERY,

    /** 발송 DLT의 메시지를 처리하지 않기로 하고 닫는 조작. */
    DLT_DISCARD,
}
