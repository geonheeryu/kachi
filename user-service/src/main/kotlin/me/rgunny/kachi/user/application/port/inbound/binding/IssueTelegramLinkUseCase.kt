package me.rgunny.kachi.user.application.port.inbound.binding

import me.rgunny.kachi.user.application.port.inbound.binding.model.IssueTelegramLinkCommand
import me.rgunny.kachi.user.application.port.inbound.binding.model.TelegramLinkResult

/**
 * 바인딩을 PENDING으로 두고 봇 연결 링크를 발급하는 유스케이스(다시 발급하면 이전 토큰은 무효).
 */
interface IssueTelegramLinkUseCase {

    fun issue(command: IssueTelegramLinkCommand): TelegramLinkResult
}
