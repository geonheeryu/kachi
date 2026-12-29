package me.rgunny.kachi.notification.worker.adapter.outbound.sender.telegram.dto

import com.fasterxml.jackson.annotation.JsonProperty

/**
 * Telegram Bot API 응답 body.
 *
 * ok가 null이면 body에 ok 필드가 없다.
 */
internal data class TelegramApiResponse(
    val ok: Boolean? = null,
    @param:JsonProperty("error_code")
    val errorCode: Int? = null,
    val description: String? = null,
    val parameters: TelegramResponseParameters? = null,
)
