package me.rgunny.kachi.ai.adapter.inbound.web

import java.util.UUID
import me.rgunny.kachi.ai.adapter.inbound.web.response.ApiResponse
import me.rgunny.kachi.ai.application.port.inbound.story.FindStorySummariesUseCase
import me.rgunny.kachi.ai.application.port.inbound.story.model.FindStorySummariesQuery
import me.rgunny.kachi.ai.domain.story.StoryId
import org.springframework.http.ResponseEntity
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.bind.annotation.RestController

/**
 * 관리자가 story 요약을 조회하는 API.
 */
@RestController
class StorySummaryAdminController(
    private val findStorySummariesUseCase: FindStorySummariesUseCase
) {

    @GetMapping(ApiPaths.ADMIN_AI_STORY_SUMMARIES, version = ApiVersions.V1)
    suspend fun findStorySummaries(
        @RequestParam storyId: UUID,
        @RequestParam(required = false) limit: Int?
    ): ResponseEntity<ApiResponse<List<StorySummaryResponse>>> {
        val result = findStorySummariesUseCase.find(
            FindStorySummariesQuery(
                storyId = StoryId.of(storyId),
                limit = limit ?: FindStorySummariesQuery.DEFAULT_LIMIT
            )
        )

        return ResponseEntity.ok(
            ApiResponse.success(result.summaries.map(StorySummaryResponse::from))
        )
    }
}
