package me.rgunny.kachi.notification.fake

import me.rgunny.kachi.notification.application.port.outbound.sender.model.SendNotificationCommand
import me.rgunny.kachi.notification.application.port.outbound.sender.model.SendNotificationResult
import me.rgunny.kachi.notification.application.port.outbound.sender.NotificationSender
import me.rgunny.kachi.notification.domain.NotificationChannel

class FakeSender(
    private val channel: NotificationChannel = NotificationChannel.SLACK,
    private val result: SendNotificationResult = SendNotificationResult.Success(),
    private val failure: RuntimeException? = null,
    private val onSend: () -> Unit = {},
) : NotificationSender {
    val commands = mutableListOf<SendNotificationCommand>()
    var sendCount = 0

    override fun supports(channel: NotificationChannel): Boolean {
        return this.channel == channel
    }

    override suspend fun send(command: SendNotificationCommand): SendNotificationResult {
        sendCount += 1
        commands += command
        onSend()
        failure?.let { throw it }
        return result
    }
}
