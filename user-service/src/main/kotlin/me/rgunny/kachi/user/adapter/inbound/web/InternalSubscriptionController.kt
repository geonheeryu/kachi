package me.rgunny.kachi.user.adapter.inbound.web

import jakarta.validation.Valid
import java.util.UUID
import me.rgunny.kachi.user.adapter.inbound.web.dto.FindSubscriptionRecipientsRequest
import me.rgunny.kachi.user.adapter.inbound.web.dto.SubscriptionRecipientPageResponse
import me.rgunny.kachi.user.adapter.inbound.web.response.ApiResponse
import me.rgunny.kachi.user.application.port.inbound.internal.FindSubscriptionRecipientsUseCase
import me.rgunny.kachi.user.application.port.inbound.internal.model.FindSubscriptionRecipientsQuery
import me.rgunny.kachi.user.domain.UserId
import org.springframework.http.ResponseEntity
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RestController

/**
 * 구독 internal API.
 */
@RestController
class InternalSubscriptionController(
    private val findSubscriptionRecipientsUseCase: FindSubscriptionRecipientsUseCase
) {

    @PostMapping(ApiPaths.INTERNAL_SUBSCRIPTION_RECIPIENTS_SEARCH, version = ApiVersions.V1)
    fun findSubscriptionRecipients(
        @Valid @RequestBody request: FindSubscriptionRecipientsRequest
    ): ResponseEntity<ApiResponse<SubscriptionRecipientPageResponse>> {
        val result = findSubscriptionRecipientsUseCase.findRecipients(
            FindSubscriptionRecipientsQuery(
                keywords = request.keywords,
                cursor = request.cursor?.let { UserId.of(UUID.fromString(it)) },
                limit = request.limitOrDefault()
            )
        )

        return ResponseEntity.ok(ApiResponse.success(SubscriptionRecipientPageResponse.from(result)))
    }
}
