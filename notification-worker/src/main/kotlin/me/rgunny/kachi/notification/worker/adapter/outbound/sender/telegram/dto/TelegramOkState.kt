package me.rgunny.kachi.notification.worker.adapter.outbound.sender.telegram.dto

/**
 * Telegram API 응답 body의 ok 필드를 확인한 상태.
 */
internal enum class TelegramOkState {

    /** body가 ok=true를 명시한 상태. */
    OK,

    /** body가 ok=false를 명시한 상태. */
    NOT_OK,

    /** body가 없거나 해석하지 못했거나 ok 필드가 없어 ok를 확인하지 못한 상태. */
    UNCONFIRMED,
}
