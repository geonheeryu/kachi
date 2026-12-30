package me.rgunny.kachi.ai.adapter.inbound.web.article

import jakarta.validation.constraints.Max
import jakarta.validation.constraints.Min
import java.util.UUID
import me.rgunny.kachi.ai.adapter.inbound.web.ApiPaths
import me.rgunny.kachi.ai.adapter.inbound.web.ApiVersions
import me.rgunny.kachi.ai.adapter.inbound.web.PageCursor
import me.rgunny.kachi.ai.adapter.inbound.web.article.response.ExcludedArticleListResponse
import me.rgunny.kachi.ai.adapter.inbound.web.article.response.StoryArticleResponse
import me.rgunny.kachi.ai.adapter.inbound.web.response.ApiResponse
import me.rgunny.kachi.ai.application.port.inbound.article.AcknowledgeArticleExclusionUseCase
import me.rgunny.kachi.ai.application.port.inbound.article.ExcludeStoryArticleUseCase
import me.rgunny.kachi.ai.application.port.inbound.article.FindExcludedArticlesUseCase
import me.rgunny.kachi.ai.application.port.inbound.article.RestoreStoryArticleUseCase
import me.rgunny.kachi.ai.application.port.inbound.article.model.AcknowledgeArticleExclusionCommand
import me.rgunny.kachi.ai.application.port.inbound.article.model.ExcludeStoryArticleCommand
import me.rgunny.kachi.ai.application.port.inbound.article.model.FindExcludedArticlesQuery
import me.rgunny.kachi.ai.application.port.inbound.article.model.RestoreStoryArticleCommand
import me.rgunny.kachi.ai.application.port.inbound.article.model.StoryArticleSnapshot
import me.rgunny.kachi.ai.application.port.outbound.story.model.ExcludedArticleCursor
import org.springframework.http.ResponseEntity
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.bind.annotation.RestController

/**
 * 관리자가 요약에서 제외한 기사를 조회하고, 되돌리거나 확인하고, 기사를 직접 빼는 API.
 */
@RestController
class StoryArticleAdminController(
    private val findExcludedArticlesUseCase: FindExcludedArticlesUseCase,
    private val restoreStoryArticleUseCase: RestoreStoryArticleUseCase,
    private val excludeStoryArticleUseCase: ExcludeStoryArticleUseCase,
    private val acknowledgeArticleExclusionUseCase: AcknowledgeArticleExclusionUseCase
) {

    @GetMapping(ApiPaths.ADMIN_AI_STORY_ARTICLES, params = ["status=EXCLUDED"], version = ApiVersions.V1)
    suspend fun findExcluded(
        @RequestParam(defaultValue = "false") acknowledged: Boolean,
        @RequestParam(required = false) cursor: String?,
        @RequestParam(defaultValue = "20") @Min(1) @Max(FindExcludedArticlesQuery.MAX_SIZE.toLong()) size: Int
    ): ResponseEntity<ApiResponse<ExcludedArticleListResponse>> {
        val result = findExcludedArticlesUseCase.find(
            FindExcludedArticlesQuery(
                acknowledged = acknowledged,
                after = cursor?.let(PageCursor::decode)?.let { ExcludedArticleCursor(excludedAt = it.at, newsId = it.id) },
                size = size
            )
        )

        return ResponseEntity.ok(ApiResponse.success(ExcludedArticleListResponse.from(result)))
    }

    @PostMapping(ApiPaths.ADMIN_AI_STORY_ARTICLE_RESTORE, version = ApiVersions.V1)
    suspend fun restore(@PathVariable newsId: UUID): ResponseEntity<ApiResponse<StoryArticleResponse>> {
        return respond(restoreStoryArticleUseCase.restore(RestoreStoryArticleCommand(newsId)))
    }

    @PostMapping(ApiPaths.ADMIN_AI_STORY_ARTICLE_EXCLUDE, version = ApiVersions.V1)
    suspend fun exclude(@PathVariable newsId: UUID): ResponseEntity<ApiResponse<StoryArticleResponse>> {
        return respond(excludeStoryArticleUseCase.exclude(ExcludeStoryArticleCommand(newsId)))
    }

    @PostMapping(ApiPaths.ADMIN_AI_STORY_ARTICLE_ACKNOWLEDGE, version = ApiVersions.V1)
    suspend fun acknowledge(@PathVariable newsId: UUID): ResponseEntity<ApiResponse<StoryArticleResponse>> {
        return respond(acknowledgeArticleExclusionUseCase.acknowledge(AcknowledgeArticleExclusionCommand(newsId)))
    }

    private fun respond(article: StoryArticleSnapshot): ResponseEntity<ApiResponse<StoryArticleResponse>> {
        return ResponseEntity.ok(ApiResponse.success(StoryArticleResponse.from(article)))
    }
}
