package me.rgunny.kachi.ai.config

import me.rgunny.kachi.ai.adapter.outbound.llm.LlmCooldownSettings
import me.rgunny.kachi.ai.adapter.outbound.llm.LlmHoldSettings
import me.rgunny.kachi.ai.domain.llm.LlmBilling
import me.rgunny.kachi.ai.domain.llm.LlmInputBudget
import me.rgunny.kachi.ai.domain.llm.LlmModel
import me.rgunny.kachi.ai.domain.llm.LlmProvider
import me.rgunny.kachi.ai.domain.llm.LlmUse
import org.springframework.boot.context.properties.ConfigurationProperties
import java.time.Duration

/**
 * 환경에 따라 달라지는 LLM 호출의 값과 선택을 담는 설정.
 */
@ConfigurationProperties(prefix = LlmProperties.PREFIX)
data class LlmProperties(
    val providers: Map<LlmProvider, ProviderProperties>,
    val models: Map<LlmModel, ModelProperties>,
    val uses: Map<LlmUse, UseProperties>,
    val guard: GuardProperties
) {
    companion object {
        const val PREFIX = "kachi.ai.llm"
    }

    /** 어느 용도에든 후보로 오른 모델. */
    val candidateModels: Set<LlmModel> = uses.values.flatMap { it.candidates }.toSet()

    init {
        LlmUse.entries.forEach { use ->
            require(use in uses) { "LLM use ${use.name}의 candidates가 없습니다" }
        }
        candidateModels.forEach { model ->
            require(model in models) { "LLM model ${model.name}의 설정이 없습니다" }
            val provider = requireNotNull(providers[model.provider]) {
                "LLM provider ${model.provider.name}의 설정이 없습니다"
            }
            require(provider.billing == LlmBilling.SELF_HOSTED || provider.apiKey.isNotBlank()) {
                "LLM provider ${model.provider.name}의 api-key가 없습니다"
            }
        }
    }

    fun candidates(use: LlmUse): List<LlmModel> = uses.getValue(use).candidates

    fun providerOf(model: LlmModel): ProviderProperties = providers.getValue(model.provider)

    fun modelOf(model: LlmModel): ModelProperties = models.getValue(model)

    /**
     * 제공자 하나에 붙는 환경 값.
     *
     * data class면 toString에 API 키가 드러난다.
     */
    class ProviderProperties(
        val baseUrl: String,
        val apiKey: String = "",
        val billing: LlmBilling,
        val connectTimeout: Duration
    ) {
        init {
            require(baseUrl.isNotBlank()) { "LLM provider base-url은 비어 있을 수 없습니다" }
            require(!connectTimeout.isNegative && !connectTimeout.isZero) {
                "LLM provider connect-timeout은 양수여야 합니다"
            }
        }
    }

    /**
     * 모델 하나의 시간 특성과 입력의 한도.
     */
    data class ModelProperties(
        val timeout: Duration,
        val slowAfter: Duration,
        val maxInputTokens: Int,
        val tokensPerCharMin: Double,
        val tokensPerCharMax: Double
    ) {
        val inputBudget: LlmInputBudget = LlmInputBudget(
            maxInputTokens = maxInputTokens,
            tokensPerCharMin = tokensPerCharMin,
            tokensPerCharMax = tokensPerCharMax
        )

        init {
            require(!slowAfter.isNegative && !slowAfter.isZero) { "LLM model slow-after는 양수여야 합니다" }
            require(slowAfter < timeout) { "LLM model slow-after는 timeout보다 짧아야 합니다" }
        }
    }

    /**
     * 용도 하나가 시도할 모델의 순서.
     */
    data class UseProperties(
        val candidates: List<LlmModel>
    ) {
        init {
            require(candidates.isNotEmpty()) { "LLM use의 candidates는 하나 이상이어야 합니다" }
            require(candidates.size == candidates.distinct().size) { "LLM use의 candidates에 같은 모델이 두 번 있습니다" }
        }
    }

    /**
     * 모델 호출을 막는 장치들의 정책.
     */
    data class GuardProperties(
        val circuitBreaker: LlmCircuitBreakerProperties,
        val cooldown: LlmCooldownSettings,
        val hold: LlmHoldSettings
    )
}
