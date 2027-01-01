package me.rgunny.kachi.notification.service.adapter.inbound.web.admin

import java.time.Instant
import me.rgunny.kachi.notification.application.port.inbound.outbox.SearchNotificationOutboxesUseCase
import me.rgunny.kachi.notification.application.port.inbound.outbox.model.NotificationOutboxSearchQuery
import me.rgunny.kachi.notification.application.port.outbound.outbox.model.NotificationOutboxSearchCursor
import me.rgunny.kachi.notification.application.port.outbound.outbox.model.NotificationOutboxSearchFilter
import me.rgunny.kachi.notification.domain.NotificationOutboxId
import me.rgunny.kachi.notification.domain.NotificationOutboxStatus
import me.rgunny.kachi.notification.service.adapter.inbound.web.ApiPaths
import me.rgunny.kachi.notification.service.adapter.inbound.web.ApiVersions
import me.rgunny.kachi.notification.service.adapter.inbound.web.TimeCursor
import me.rgunny.kachi.notification.service.adapter.inbound.web.TimeCursorCodec
import me.rgunny.kachi.notification.service.adapter.inbound.web.admin.response.NotificationOutboxAdminListResponse
import me.rgunny.kachi.notification.service.adapter.inbound.web.requireStorable
import me.rgunny.kachi.notification.service.adapter.inbound.web.response.ApiResponse
import org.springframework.http.ResponseEntity
import org.springframework.util.MultiValueMap
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.bind.annotation.RestController

/**
 * 관리자의 알림 outbox 검색 API adapter.
 */
@RestController
class NotificationOutboxSearchController(
    private val searchNotificationOutboxesUseCase: SearchNotificationOutboxesUseCase,
) {

    /**
     * 만든 시각이 [from]부터 [until] 전까지인 outbox를 상태로 걸러 최근 순으로 나눠 돌려주는 함수.
     */
    @GetMapping(ApiPaths.ADMIN_NOTIFICATION_OUTBOXES, version = ApiVersions.V1)
    suspend fun search(
        @RequestParam from: Instant,
        @RequestParam until: Instant,
        @RequestParam(required = false) status: Set<NotificationOutboxStatus?>?,
        @RequestParam(required = false) cursor: String?,
        @RequestParam(defaultValue = "20") size: Int,
        @RequestParam parameters: MultiValueMap<String, String>,
    ): ResponseEntity<ApiResponse<NotificationOutboxAdminListResponse>> {
        parameters.requireSingleValues()

        val page = searchNotificationOutboxesUseCase.search(
            NotificationOutboxSearchQuery(
                filter = NotificationOutboxSearchFilter(
                    statuses = status.orEmpty().requireNoBlank(),
                    from = from.requireStorable(),
                    until = until.requireStorable(),
                ),
                after = cursor?.let(TimeCursorCodec::decode)
                    ?.let { NotificationOutboxSearchCursor(it.at, NotificationOutboxId.of(it.id)) },
                size = size,
            )
        )
        val nextCursor = page.next?.let { TimeCursorCodec.encode(TimeCursor(it.createdAt, it.outboxId.id)) }

        return ResponseEntity.ok(ApiResponse.success(NotificationOutboxAdminListResponse.from(page.outboxes, nextCursor)))
    }
}
