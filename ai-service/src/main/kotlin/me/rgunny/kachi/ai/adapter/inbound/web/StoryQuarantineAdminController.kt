package me.rgunny.kachi.ai.adapter.inbound.web

import java.util.UUID
import me.rgunny.kachi.ai.adapter.inbound.web.response.ApiResponse
import me.rgunny.kachi.ai.application.port.inbound.quarantine.FindStoryQuarantinesUseCase
import me.rgunny.kachi.ai.application.port.inbound.quarantine.ReleaseStoryQuarantineUseCase
import me.rgunny.kachi.ai.application.port.inbound.quarantine.model.FindStoryQuarantinesQuery
import me.rgunny.kachi.ai.application.port.inbound.quarantine.model.ReleaseStoryQuarantineCommand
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
    private val releaseStoryQuarantineUseCase: ReleaseStoryQuarantineUseCase
) {

    @GetMapping(ApiPaths.ADMIN_AI_STORY_QUARANTINES, version = ApiVersions.V1)
    suspend fun findQuarantines(
        @RequestParam(required = false) status: StoryQuarantineStatus?
    ): ResponseEntity<ApiResponse<List<StoryQuarantineResponse>>> {
        val result = findStoryQuarantinesUseCase.find(FindStoryQuarantinesQuery(status = status))

        return ResponseEntity.ok(
            ApiResponse.success(result.quarantines.map(StoryQuarantineResponse::from))
        )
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
