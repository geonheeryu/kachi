package me.rgunny.kachi.notification.application.port.inbound.admin

import java.util.UUID
import me.rgunny.kachi.notification.application.port.inbound.admin.model.ResendNotificationsCommand
import me.rgunny.kachi.notification.application.port.inbound.admin.model.ResendNotificationsResult

/**
 * 관리자가 고른 알림 여러 건을 다시 보내는 유스케이스.
 */
interface ResendNotificationsUseCase {

    /**
     * 고른 알림을 차례로 접수하고 알림마다의 결과를 돌려주는 함수.
     *
     * 알림마다 따로 저장하므로 거부된 알림이 있어도 나머지는 접수된다.
     * 결과를 알 수 없는 알림이 나오면 그 뒤의 알림은 시도하지 않는다.
     * 결과를 알 수 없거나 시도하지 않은 알림은 같은 횟수로 다시 요청해도 두 번 접수되지 않는다.
     */
    suspend fun resend(command: ResendNotificationsCommand, adminId: UUID): ResendNotificationsResult
}
