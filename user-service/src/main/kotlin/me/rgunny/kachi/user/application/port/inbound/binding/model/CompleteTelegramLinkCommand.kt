package me.rgunny.kachi.user.application.port.inbound.binding.model

/**
 * 봇이 `/start` 뒤에서 받은 [token]과 그 메시지를 보낸 chat의 id.
 */
data class CompleteTelegramLinkCommand(
    val token: String,
    val chatId: String
)
