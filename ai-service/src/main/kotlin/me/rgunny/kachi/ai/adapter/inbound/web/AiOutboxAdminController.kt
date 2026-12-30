package me.rgunny.kachi.ai.adapter.inbound.web

import me.rgunny.kachi.ai.adapter.inbound.web.response.ApiResponse
import me.rgunny.kachi.ai.application.port.inbound.outbox.FindAiOutboxesUseCase
import me.rgunny.kachi.ai.application.port.inbound.outbox.RecoverAiOutboxUseCase
import me.rgunny.kachi.ai.application.port.inbound.outbox.model.FindAiOutboxesQuery
import me.rgunny.kachi.ai.application.port.inbound.outbox.model.RecoverAiOutboxCommand
import me.rgunny.kachi.ai.domain.outbox.AiOutboxId
import me.rgunny.kachi.ai.domain.outbox.AiOutboxStatus
import org.springframework.http.ResponseEntity
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.bind.annotation.RestController
import java.util.UUID

/**
 * 관리자가 outbox를 조회하고 복구하는 API.
 *
 * 복구는 상태 전이까지만 하고, 발행은 relay가 한다.
 */
@RestController
class AiOutboxAdminController(
    private val findAiOutboxesUseCase: FindAiOutboxesUseCase,
    private val recoverAiOutboxUseCase: RecoverAiOutboxUseCase
) {

    @GetMapping(ApiPaths.ADMIN_AI_OUTBOXES, version = ApiVersions.V1)
    suspend fun findOutboxes(
        @RequestParam(required = false) status: AiOutboxStatus?,
        @RequestParam(required = false) limit: Int?
    ): ResponseEntity<ApiResponse<List<AiOutboxResponse>>> {
        val result = findAiOutboxesUseCase.find(
            FindAiOutboxesQuery(
                status = status ?: FindAiOutboxesQuery.DEFAULT_STATUS,
                limit = limit ?: FindAiOutboxesQuery.DEFAULT_LIMIT
            )
        )

        return ResponseEntity.ok(ApiResponse.success(result.outboxes.map(AiOutboxResponse::from)))
    }

    @PostMapping(ApiPaths.ADMIN_AI_OUTBOX_RECOVER, version = ApiVersions.V1)
    suspend fun recover(
        @PathVariable outboxId: UUID
    ): ResponseEntity<ApiResponse<RecoverAiOutboxResponse>> {
        val result = recoverAiOutboxUseCase.recover(RecoverAiOutboxCommand(AiOutboxId.of(outboxId)))

        return ResponseEntity.ok(ApiResponse.success(RecoverAiOutboxResponse.from(result)))
    }
}
