package me.rgunny.kachi.notification.service.adapter.inbound.web.admin

import java.time.Instant
import me.rgunny.kachi.notification.application.port.inbound.dlt.SearchNotificationDltMessagesUseCase
import me.rgunny.kachi.notification.application.port.inbound.dlt.model.NotificationDltMessageSearchQuery
import me.rgunny.kachi.notification.application.port.outbound.dlt.model.NotificationDltMessageSearchCursor
import me.rgunny.kachi.notification.application.port.outbound.dlt.model.NotificationDltMessageSearchFilter
import me.rgunny.kachi.notification.domain.NotificationDltMessageId
import me.rgunny.kachi.notification.domain.NotificationDltMessageStatus
import me.rgunny.kachi.notification.service.adapter.inbound.web.ApiPaths
import me.rgunny.kachi.notification.service.adapter.inbound.web.ApiVersions
import me.rgunny.kachi.notification.service.adapter.inbound.web.TimeCursor
import me.rgunny.kachi.notification.service.adapter.inbound.web.TimeCursorCodec
import me.rgunny.kachi.notification.service.adapter.inbound.web.admin.response.NotificationDltMessageAdminListResponse
import me.rgunny.kachi.notification.service.adapter.inbound.web.requireStorable
import me.rgunny.kachi.notification.service.adapter.inbound.web.response.ApiResponse
import org.springframework.http.ResponseEntity
import org.springframework.util.MultiValueMap
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.bind.annotation.RestController

/**
 * 관리자의 발송 DLT의 메시지 검색 API adapter.
 */
@RestController
class NotificationDltMessageSearchController(
    private val searchNotificationDltMessagesUseCase: SearchNotificationDltMessagesUseCase,
) {

    /**
     * DLT에 들어간 시각이 [from]부터 [until] 전까지인 DLT 메시지를 상태로 걸러 최근 순으로 나눠 돌려주는 함수.
     */
    @GetMapping(ApiPaths.ADMIN_NOTIFICATION_DLT_MESSAGES, version = ApiVersions.V1)
    suspend fun search(
        @RequestParam from: Instant,
        @RequestParam until: Instant,
        @RequestParam(required = false) status: Set<NotificationDltMessageStatus?>?,
        @RequestParam(required = false) cursor: String?,
        @RequestParam(defaultValue = "20") size: Int,
        @RequestParam parameters: MultiValueMap<String, String>,
    ): ResponseEntity<ApiResponse<NotificationDltMessageAdminListResponse>> {
        parameters.requireSingleValues()

        val page = searchNotificationDltMessagesUseCase.search(
            NotificationDltMessageSearchQuery(
                filter = NotificationDltMessageSearchFilter(
                    statuses = status.orEmpty().requireNoBlank(),
                    from = from.requireStorable(),
                    until = until.requireStorable(),
                ),
                after = cursor?.let(TimeCursorCodec::decode)
                    ?.let { NotificationDltMessageSearchCursor(it.at, NotificationDltMessageId.of(it.id)) },
                size = size,
            )
        )
        val nextCursor = page.next?.let { TimeCursorCodec.encode(TimeCursor(it.deadLetteredAt, it.messageId.id)) }

        return ResponseEntity.ok(ApiResponse.success(NotificationDltMessageAdminListResponse.from(page.messages, nextCursor)))
    }
}
