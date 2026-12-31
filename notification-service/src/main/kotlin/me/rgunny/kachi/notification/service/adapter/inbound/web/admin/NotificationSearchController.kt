package me.rgunny.kachi.notification.service.adapter.inbound.web.admin

import java.time.Instant
import me.rgunny.kachi.notification.application.port.inbound.search.SearchNotificationsUseCase
import me.rgunny.kachi.notification.application.port.inbound.search.model.NotificationSearchQuery
import me.rgunny.kachi.notification.application.port.outbound.notification.model.NotificationSearchCursor
import me.rgunny.kachi.notification.application.port.outbound.notification.model.NotificationSearchFilter
import me.rgunny.kachi.notification.domain.NotificationChannel
import me.rgunny.kachi.notification.domain.NotificationId
import me.rgunny.kachi.notification.domain.NotificationStatus
import me.rgunny.kachi.notification.service.adapter.inbound.web.ApiPaths
import me.rgunny.kachi.notification.service.adapter.inbound.web.ApiVersions
import me.rgunny.kachi.notification.service.adapter.inbound.web.TimeCursor
import me.rgunny.kachi.notification.service.adapter.inbound.web.TimeCursorCodec
import me.rgunny.kachi.notification.service.adapter.inbound.web.admin.response.NotificationAdminListResponse
import me.rgunny.kachi.notification.service.adapter.inbound.web.requireStorable
import me.rgunny.kachi.notification.service.adapter.inbound.web.response.ApiResponse
import org.springframework.http.ResponseEntity
import org.springframework.util.MultiValueMap
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.bind.annotation.RestController

/**
 * 관리자의 알림 검색 API adapter.
 */
@RestController
class NotificationSearchController(
    private val searchNotificationsUseCase: SearchNotificationsUseCase,
) {

    /**
     * 접수 시각이 [from]부터 [until] 전까지인 알림을 조건으로 걸러 최근 순으로 나눠 돌려주는 함수.
     */
    @GetMapping(ApiPaths.ADMIN_NOTIFICATIONS, params = ["!$REQUEST_ID"], version = ApiVersions.V1)
    suspend fun search(
        @RequestParam from: Instant,
        @RequestParam until: Instant,
        @RequestParam(required = false) status: Set<NotificationStatus?>?,
        @RequestParam(required = false) channel: NotificationChannel?,
        @RequestParam(required = false) recipientId: String?,
        @RequestParam(required = false) failureReason: String?,
        @RequestParam(defaultValue = "false") excludeResent: Boolean,
        @RequestParam(required = false) cursor: String?,
        @RequestParam(defaultValue = "20") size: Int,
        @RequestParam parameters: MultiValueMap<String, String>,
    ): ResponseEntity<ApiResponse<NotificationAdminListResponse>> {
        parameters.requireSingleValues()
        require(failureReason == null || failureReason.length <= MAX_FAILURE_REASON_LENGTH) {
            "failureReason must be at most $MAX_FAILURE_REASON_LENGTH characters"
        }

        val page = searchNotificationsUseCase.search(
            NotificationSearchQuery(
                filter = NotificationSearchFilter(
                    statuses = status.orEmpty().requireNoBlank(),
                    channel = channel,
                    recipientId = recipientId,
                    failureReason = failureReason,
                    excludeResent = excludeResent,
                    from = from.requireStorable(),
                    until = until.requireStorable(),
                ),
                after = cursor?.let(TimeCursorCodec::decode)
                    ?.let { NotificationSearchCursor(it.at, NotificationId.of(it.id)) },
                size = size,
            )
        )
        val nextCursor = page.next?.let { TimeCursorCodec.encode(TimeCursor(it.requestedAt, it.notificationId.id)) }

        return ResponseEntity.ok(ApiResponse.success(NotificationAdminListResponse.from(page.notifications, nextCursor)))
    }

    /**
     * 요청 식별자의 알림을 목록으로 돌려주는 함수(없으면 빈 목록).
     */
    @GetMapping(ApiPaths.ADMIN_NOTIFICATIONS, params = [REQUEST_ID], version = ApiVersions.V1)
    suspend fun findByRequestId(
        @RequestParam parameters: MultiValueMap<String, String>,
    ): ResponseEntity<ApiResponse<NotificationAdminListResponse>> {
        require(parameters.keys == setOf(REQUEST_ID)) { "$REQUEST_ID cannot be combined with other parameters" }
        parameters.requireSingleValues()

        val found = searchNotificationsUseCase.findByRequestId(parameters.getValue(REQUEST_ID).single())

        return ResponseEntity.ok(ApiResponse.success(NotificationAdminListResponse.from(listOfNotNull(found), nextCursor = null)))
    }
}

private const val REQUEST_ID = "requestId"
private const val STATUS = "status"
private const val MAX_FAILURE_REASON_LENGTH = 200

/**
 * Spring은 빈 값을 null로 바꾸고 여러 값 가운데 하나만 넘겨, 조건이 빠진 검색이 된다.
 */
private fun MultiValueMap<String, String>.requireSingleValues() {
    forEach { (name, values) ->
        require(values.none { it.isNullOrBlank() }) { "$name must not be blank" }
        require(name == STATUS || values.size == 1) { "$name must appear once" }
    }
}

/**
 * Spring은 값 하나를 쉼표로 나누고 빈 조각을 null로 바꾼다.
 */
private fun Set<NotificationStatus?>.requireNoBlank(): Set<NotificationStatus> {
    return mapTo(mutableSetOf()) { requireNotNull(it) { "$STATUS must not be blank" } }
}
