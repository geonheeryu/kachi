package me.rgunny.kachi.notification.service.adapter.inbound.web.admin

import java.time.Instant
import me.rgunny.kachi.notification.application.port.inbound.operation.ListNotificationOperationsUseCase
import me.rgunny.kachi.notification.application.port.inbound.operation.model.NotificationOperationQuery
import me.rgunny.kachi.notification.application.port.outbound.operation.model.NotificationOperationCursor
import me.rgunny.kachi.notification.application.port.outbound.operation.model.NotificationOperationFilter
import me.rgunny.kachi.notification.domain.NotificationOperationId
import me.rgunny.kachi.notification.domain.NotificationOperationType
import me.rgunny.kachi.notification.service.adapter.inbound.web.ApiPaths
import me.rgunny.kachi.notification.service.adapter.inbound.web.ApiVersions
import me.rgunny.kachi.notification.service.adapter.inbound.web.TimeCursor
import me.rgunny.kachi.notification.service.adapter.inbound.web.TimeCursorCodec
import me.rgunny.kachi.notification.service.adapter.inbound.web.admin.response.NotificationOperationListResponse
import me.rgunny.kachi.notification.service.adapter.inbound.web.requireStorable
import me.rgunny.kachi.notification.service.adapter.inbound.web.response.ApiResponse
import org.springframework.http.ResponseEntity
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.bind.annotation.RestController

/**
 * 관리자의 조작 기록 조회 API adapter.
 */
@RestController
class NotificationOperationController(
    private val listNotificationOperationsUseCase: ListNotificationOperationsUseCase,
) {

    /**
     * [from]부터 [until] 전까지의 조작 기록을 최근 순으로 나눠 돌려주는 함수.
     */
    @GetMapping(ApiPaths.ADMIN_NOTIFICATION_OPERATIONS, version = ApiVersions.V1)
    suspend fun list(
        @RequestParam from: Instant,
        @RequestParam until: Instant,
        @RequestParam(required = false) type: NotificationOperationType?,
        @RequestParam(required = false) cursor: String?,
        @RequestParam(defaultValue = "20") size: Int,
    ): ResponseEntity<ApiResponse<NotificationOperationListResponse>> {
        val page = listNotificationOperationsUseCase.list(
            NotificationOperationQuery(
                filter = NotificationOperationFilter(type, from.requireStorable(), until.requireStorable()),
                after = cursor?.let(TimeCursorCodec::decode)
                    ?.let { NotificationOperationCursor(it.at, NotificationOperationId.of(it.id)) },
                size = size,
            )
        )

        val nextCursor = page.next?.let { TimeCursorCodec.encode(TimeCursor(it.operatedAt, it.operationId.id)) }

        return ResponseEntity.ok(ApiResponse.success(NotificationOperationListResponse.from(page, nextCursor)))
    }
}
