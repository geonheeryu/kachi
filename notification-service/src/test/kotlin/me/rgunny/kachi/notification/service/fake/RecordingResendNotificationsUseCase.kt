package me.rgunny.kachi.notification.service.fake

import java.util.UUID
import me.rgunny.kachi.notification.application.port.inbound.resend.ResendNotificationsUseCase
import me.rgunny.kachi.notification.application.port.inbound.resend.model.ResendNotificationsCommand
import me.rgunny.kachi.notification.application.port.inbound.resend.model.ResendNotificationsResult
import me.rgunny.kachi.notification.application.port.inbound.resend.model.ResendOutcome

/**
 * 받은 요청을 기록하고 정해 둔 결과를 돌려주는 여러 건 재발송 유스케이스.
 */
class RecordingResendNotificationsUseCase : ResendNotificationsUseCase {
    val commands = mutableListOf<ResendNotificationsCommand>()
    val adminIds = mutableListOf<UUID>()
    var outcomes = emptyList<ResendOutcome>()

    override suspend fun resend(command: ResendNotificationsCommand, adminId: UUID): ResendNotificationsResult {
        commands += command
        adminIds += adminId
        return ResendNotificationsResult(outcomes)
    }

    fun reset() {
        commands.clear()
        adminIds.clear()
        outcomes = emptyList()
    }
}
