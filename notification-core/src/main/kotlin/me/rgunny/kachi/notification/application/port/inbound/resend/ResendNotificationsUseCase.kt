package me.rgunny.kachi.notification.application.port.inbound.resend

import java.util.UUID
import me.rgunny.kachi.notification.application.port.inbound.resend.model.ResendNotificationsCommand
import me.rgunny.kachi.notification.application.port.inbound.resend.model.ResendNotificationsResult

/**
 * 관리자가 고른 알림 여러 건을 다시 보내는 유스케이스.
 */
interface ResendNotificationsUseCase {

    /**
     * 고른 알림을 차례로 접수하고 알림마다의 결과를 돌려주는 함수.
     *
     * 거부된 알림은 건너뛰고, 결과를 알 수 없는 알림이 나오면 그 뒤의 알림은 시도하지 않는다.
     */
    suspend fun resend(command: ResendNotificationsCommand, adminId: UUID): ResendNotificationsResult
}
