package me.rgunny.kachi.collector.adapter.inbound.web

import me.rgunny.kachi.collector.adapter.inbound.collection.NewsCollectionExecutionResult
import me.rgunny.kachi.collector.adapter.inbound.collection.NewsCollectionExecutor
import me.rgunny.kachi.collector.adapter.inbound.web.response.ApiResponse
import me.rgunny.kachi.collector.adapter.inbound.web.response.ErrorCode
import me.rgunny.kachi.collector.application.port.inbound.collection.model.CollectNewsCommand
import me.rgunny.kachi.collector.domain.CollectedKeyword
import me.rgunny.kachi.collector.domain.NewsSource
import org.slf4j.LoggerFactory
import org.springframework.http.ResponseEntity
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RestController

/**
 * 관리자가 뉴스 수집을 수동으로 실행하는 API.
 */
@RestController
class NewsCollectionAdminController(
    private val executor: NewsCollectionExecutor
) {

    @PostMapping(ApiPaths.ADMIN_COLLECTIONS_NEWS, version = ApiVersions.V1)
    suspend fun collectNews(
        @RequestBody(required = false) request: CollectNewsRequest?
    ): ResponseEntity<ApiResponse<*>> {
        // 1. 요청 body를 수집 command로 변환하고 중복 실행 방지 컴포넌트에 위임한다.
        val command = request.toCommand()
        log.info(
            "Manual news collection requested: keywords={}, sources={}",
            command.keywords.size,
            command.sources.ifEmpty { "ALL" }
        )

        return when (val result = executor.execute(command)) {
            is NewsCollectionExecutionResult.AlreadyRunning -> {
                log.info(
                    "Manual news collection skipped because another collection is running: startedAt={}",
                    result.runningCollection.startedAt
                )

                // 2. 이미 실행 중이면 클라이언트가 재시도 여부를 판단할 수 있도록 409를 반환한다.
                ResponseEntity.status(ErrorCode.COLLECTION_ALREADY_RUNNING.status)
                    .body(ApiResponse.failure(ErrorCode.COLLECTION_ALREADY_RUNNING))
            }

            is NewsCollectionExecutionResult.Started -> {
                log.info(
                    "Manual news collection finished: runId={}, status={}, collected={}, duplicated={}, failures={}",
                    result.result.id.value,
                    result.result.status,
                    result.result.collectedCount,
                    result.result.duplicateCount,
                    result.result.failureCount
                )

                // 3. 실행이 시작되어 완료된 결과를 응답 DTO로 변환한다.
                ResponseEntity.ok(ApiResponse.success(CollectionRunResponse.from(result.result)))
            }

            is NewsCollectionExecutionResult.LockUnavailable -> {
                log.warn(
                    "Manual news collection skipped because the execution lock could not be checked",
                    result.cause
                )

                // 4. 이미 실행 중이라 막힌 것과 달리 장애이므로 503으로 구분해 알린다.
                ResponseEntity.status(ErrorCode.COLLECTION_LOCK_UNAVAILABLE.status)
                    .body(ApiResponse.failure(ErrorCode.COLLECTION_LOCK_UNAVAILABLE))
            }
        }
    }

    private fun CollectNewsRequest?.toCommand(): CollectNewsCommand {
        val requestOrDefault = this ?: CollectNewsRequest()

        // 요청 body가 없으면 전체 활성 키워드 수집으로 본다.
        // keywords가 비어 있으면 CollectNewsService가 user-service에서 활성 키워드를 조회한다.
        return CollectNewsCommand(
            keywords = requestOrDefault.keywords.map(CollectedKeyword::of),
            sources = requestOrDefault.sources.map { NewsSource.valueOf(it.trim().uppercase()) }.toSet()
        )
    }

    private companion object {
        val log = LoggerFactory.getLogger(NewsCollectionAdminController::class.java)
    }
}
