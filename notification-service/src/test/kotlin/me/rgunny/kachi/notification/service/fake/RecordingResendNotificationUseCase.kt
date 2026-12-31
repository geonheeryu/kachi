package me.rgunny.kachi.notification.service.fake

import java.util.UUID
import me.rgunny.kachi.notification.application.port.inbound.admin.ResendNotificationUseCase
import me.rgunny.kachi.notification.application.port.inbound.admin.model.ResendNotificationCommand
import me.rgunny.kachi.notification.application.port.inbound.admin.model.ResendNotificationResult

/**
 * 받은 요청을 기록하고 정해 둔 결과나 실패를 돌려주는 재발송 유스케이스.
 */
class RecordingResendNotificationUseCase : ResendNotificationUseCase {
    val commands = mutableListOf<ResendNotificationCommand>()
    var result: ResendNotificationResult? = null
    var failure: RuntimeException? = null

    override suspend fun resend(command: ResendNotificationCommand): ResendNotificationResult {
        commands += command
        failure?.let { throw it }
        return requireNotNull(result)
    }

    override suspend fun resend(command: ResendNotificationCommand, adminId: UUID): ResendNotificationResult {
        throw UnsupportedOperationException("controller does not record operations")
    }
}
