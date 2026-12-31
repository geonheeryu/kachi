package me.rgunny.kachi.user.application.port.inbound.binding.model

import me.rgunny.kachi.user.domain.UserId

/**
 * 연결 링크를 받을 사용자.
 */
data class IssueTelegramLinkCommand(
    val userId: UserId
)
