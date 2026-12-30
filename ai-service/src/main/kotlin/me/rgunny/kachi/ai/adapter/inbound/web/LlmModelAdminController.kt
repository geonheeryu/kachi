package me.rgunny.kachi.ai.adapter.inbound.web

import me.rgunny.kachi.ai.adapter.inbound.web.response.ApiResponse
import me.rgunny.kachi.ai.adapter.inbound.web.response.ErrorCode
import me.rgunny.kachi.ai.application.port.outbound.llm.LlmProviderAdminPort
import me.rgunny.kachi.ai.domain.llm.LlmModel
import org.springframework.http.ResponseEntity
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RestController

/**
 * 관리자가 LLM 모델의 상태를 조회하고, 차단을 해제하고, 모델을 직접 호출해 보는 API.
 */
@RestController
class LlmModelAdminController(
    private val llmProviderAdminPort: LlmProviderAdminPort
) {

    @GetMapping(ApiPaths.ADMIN_LLM_MODELS, version = ApiVersions.V1)
    fun findModels(): ResponseEntity<ApiResponse<List<LlmModelStatusResponse>>> {
        return ResponseEntity.ok(
            ApiResponse.success(llmProviderAdminPort.statuses().map(LlmModelStatusResponse::from))
        )
    }

    @PostMapping(ApiPaths.ADMIN_LLM_MODEL_RESET, version = ApiVersions.V1)
    fun reset(
        @PathVariable model: LlmModel
    ): ResponseEntity<ApiResponse<*>> {
        if (!llmProviderAdminPort.reset(model)) {
            return notCandidate()
        }

        // 되돌린 결과를 호출자가 바로 확인할 수 있도록 reset 후 상태를 응답한다.
        val status = llmProviderAdminPort.statuses().first { it.model == model }

        return ResponseEntity.ok(ApiResponse.success(LlmModelStatusResponse.from(status)))
    }

    /**
     * 지정한 모델 하나를 실제로 호출해 보는 함수.
     *
     * 과금되는 제공자의 모델이면 호출마다 비용이 든다.
     */
    @PostMapping(ApiPaths.ADMIN_LLM_MODEL_PROBE, version = ApiVersions.V1)
    suspend fun probe(
        @PathVariable model: LlmModel
    ): ResponseEntity<ApiResponse<*>> {
        val result = llmProviderAdminPort.probe(model) ?: return notCandidate()

        return ResponseEntity.ok(ApiResponse.success(LlmProbeResponse.from(result)))
    }

    private fun notCandidate(): ResponseEntity<ApiResponse<*>> {
        return ResponseEntity.status(ErrorCode.LLM_MODEL_NOT_CANDIDATE.status)
            .body(ApiResponse.failure(ErrorCode.LLM_MODEL_NOT_CANDIDATE))
    }
}
