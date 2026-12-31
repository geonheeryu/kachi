package me.rgunny.kachi.user.adapter.inbound.web.fake

import me.rgunny.kachi.user.application.port.inbound.binding.CompleteTelegramLinkUseCase
import me.rgunny.kachi.user.application.port.inbound.binding.model.CompleteTelegramLinkCommand

/**
 * 연결 완료 유스케이스 대역([exception]을 넣으면 그 예외를 던짐).
 */
class FakeCompleteTelegramLinkUseCase : CompleteTelegramLinkUseCase {
    var exception: RuntimeException? = null
    lateinit var command: CompleteTelegramLinkCommand

    override fun complete(command: CompleteTelegramLinkCommand) {
        exception?.let { throw it }
        this.command = command
    }
}
