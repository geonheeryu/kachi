package me.rgunny.kachi.notification.service.adapter.inbound.web.admin

import me.rgunny.kachi.notification.application.port.inbound.admin.model.NotificationHistoryQuery
import me.rgunny.kachi.notification.application.port.inbound.admin.NotificationAdminUseCase
import me.rgunny.kachi.notification.domain.NotificationId
import me.rgunny.kachi.notification.service.adapter.inbound.web.ApiPaths
import me.rgunny.kachi.notification.service.adapter.inbound.web.ApiVersions
import me.rgunny.kachi.notification.service.adapter.inbound.web.admin.response.NotificationHistoryListResponse
import me.rgunny.kachi.notification.service.adapter.inbound.web.response.ApiResponse
import org.springframework.http.ResponseEntity
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.bind.annotation.RestController
import java.util.UUID

/**
 * 알림의 상태 전이 history 운영 API adapter.
 */
@RestController
class NotificationAdminController(
    private val notificationAdminUseCase: NotificationAdminUseCase,
) {

    /**
     * 알림 한 건의 상태 전이 history를 돌려주는 함수.
     */
    @GetMapping(ApiPaths.ADMIN_NOTIFICATION_HISTORIES, version = ApiVersions.V1)
    suspend fun findHistories(
        @PathVariable notificationId: UUID,
        @RequestParam(defaultValue = "100") limit: Int,
    ): ResponseEntity<ApiResponse<NotificationHistoryListResponse>> {
        val result = notificationAdminUseCase.findHistories(
            NotificationHistoryQuery(
                notificationId = NotificationId.of(notificationId),
                batchSize = limit,
            )
        )

        return ResponseEntity.ok(
            ApiResponse.success(NotificationHistoryListResponse.from(result))
        )
    }
}
