package me.rgunny.kachi.ai.adapter.inbound.web.quarantine

import jakarta.validation.constraints.Max
import jakarta.validation.constraints.Min
import java.util.UUID
import me.rgunny.kachi.ai.adapter.inbound.web.ApiPaths
import me.rgunny.kachi.ai.adapter.inbound.web.ApiVersions
import me.rgunny.kachi.ai.adapter.inbound.web.PageCursor
import me.rgunny.kachi.ai.adapter.inbound.web.quarantine.response.StoryQuarantineDetailResponse
import me.rgunny.kachi.ai.adapter.inbound.web.quarantine.response.StoryQuarantineListResponse
import me.rgunny.kachi.ai.adapter.inbound.web.quarantine.response.StoryQuarantineResponse
import me.rgunny.kachi.ai.adapter.inbound.web.response.ApiResponse
import me.rgunny.kachi.ai.application.port.inbound.quarantine.FindStoryQuarantineDetailUseCase
import me.rgunny.kachi.ai.application.port.inbound.quarantine.FindStoryQuarantinesUseCase
import me.rgunny.kachi.ai.application.port.inbound.quarantine.ReleaseStoryQuarantineUseCase
import me.rgunny.kachi.ai.application.port.inbound.quarantine.model.FindStoryQuarantineDetailQuery
import me.rgunny.kachi.ai.application.port.inbound.quarantine.model.FindStoryQuarantinesQuery
import me.rgunny.kachi.ai.application.port.inbound.quarantine.model.ReleaseStoryQuarantineCommand
import me.rgunny.kachi.ai.application.port.outbound.quarantine.model.StoryQuarantineCursor
import me.rgunny.kachi.ai.domain.quarantine.StoryQuarantineId
import me.rgunny.kachi.ai.domain.quarantine.StoryQuarantineStatus
import me.rgunny.kachi.ai.domain.story.StoryId
import org.springframework.http.ResponseEntity
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.bind.annotation.RestController

/**
 * 관리자가 story 격리를 조회하고 해제하는 API.
 */
@RestController
class StoryQuarantineAdminController(
    private val findStoryQuarantinesUseCase: FindStoryQuarantinesUseCase,
    private val findStoryQuarantineDetailUseCase: FindStoryQuarantineDetailUseCase,
    private val releaseStoryQuarantineUseCase: ReleaseStoryQuarantineUseCase
) {

    @GetMapping(ApiPaths.ADMIN_AI_STORY_QUARANTINES, version = ApiVersions.V1)
    suspend fun findQuarantines(
        @RequestParam(defaultValue = "QUARANTINED") status: StoryQuarantineStatus,
        @RequestParam(required = false) cursor: String?,
        @RequestParam(defaultValue = "20") @Min(1) @Max(FindStoryQuarantinesQuery.MAX_SIZE.toLong()) size: Int
    ): ResponseEntity<ApiResponse<StoryQuarantineListResponse>> {
        val result = findStoryQuarantinesUseCase.find(
            FindStoryQuarantinesQuery(
                status = status,
                after = cursor?.let(PageCursor::decode)?.let {
                    StoryQuarantineCursor(quarantinedAt = it.at, quarantineId = StoryQuarantineId.of(it.id))
                },
                size = size
            )
        )

        return ResponseEntity.ok(ApiResponse.success(StoryQuarantineListResponse.from(result)))
    }

    @GetMapping(ApiPaths.ADMIN_AI_STORY_QUARANTINE, version = ApiVersions.V1)
    suspend fun findQuarantine(
        @PathVariable storyId: UUID
    ): ResponseEntity<ApiResponse<StoryQuarantineDetailResponse>> {
        val detail = findStoryQuarantineDetailUseCase.find(FindStoryQuarantineDetailQuery(StoryId.of(storyId)))

        return ResponseEntity.ok(ApiResponse.success(StoryQuarantineDetailResponse.from(detail)))
    }

    @PostMapping(ApiPaths.ADMIN_AI_STORY_QUARANTINE_RELEASE, version = ApiVersions.V1)
    suspend fun release(
        @PathVariable storyId: UUID
    ): ResponseEntity<ApiResponse<StoryQuarantineResponse>> {
        val result = releaseStoryQuarantineUseCase.release(
            ReleaseStoryQuarantineCommand(storyId = StoryId.of(storyId))
        )

        return ResponseEntity.ok(ApiResponse.success(StoryQuarantineResponse.from(result.quarantine)))
    }
}
