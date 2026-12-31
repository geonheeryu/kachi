package me.rgunny.kachi.ai.config

import io.github.resilience4j.circuitbreaker.CircuitBreakerRegistry
import me.rgunny.kachi.ai.adapter.monitoring.LlmMetrics
import me.rgunny.kachi.ai.adapter.outbound.llm.GuardedLlmModel
import me.rgunny.kachi.ai.adapter.outbound.llm.GuardedLlmModelAdmin
import me.rgunny.kachi.ai.adapter.outbound.llm.LlmCompletionClient
import me.rgunny.kachi.ai.adapter.outbound.llm.LlmConnectionSettings
import me.rgunny.kachi.ai.adapter.outbound.llm.MeteredLlmCompletionClient
import me.rgunny.kachi.ai.adapter.outbound.llm.MeteredLlmModel
import me.rgunny.kachi.ai.adapter.outbound.llm.PromptingLlmModel
import me.rgunny.kachi.ai.adapter.outbound.llm.ProviderHoldRegistry
import me.rgunny.kachi.ai.adapter.outbound.llm.RoutingLlmProvider
import me.rgunny.kachi.ai.adapter.outbound.llm.openai.OpenAiChatClientFactory
import me.rgunny.kachi.ai.application.port.outbound.llm.LlmProviderAdminPort
import me.rgunny.kachi.ai.application.port.outbound.llm.LlmProviderPort
import me.rgunny.kachi.ai.domain.llm.LlmApi
import me.rgunny.kachi.ai.domain.llm.LlmModel
import me.rgunny.kachi.ai.domain.llm.LlmProvider
import me.rgunny.kachi.ai.domain.llm.LlmUse
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import tools.jackson.databind.json.JsonMapper
import java.time.Clock
import java.time.Duration
import java.time.Instant

/**
 * LLM 호출 층을 조립하는 설정.
 */
@Configuration
class LlmConfig {

    /**
     * 같은 제공자의 가드들이 함께 볼 제공자 보류 registry를 만드는 함수.
     */
    @Bean
    fun providerHoldRegistry(): ProviderHoldRegistry = ProviderHoldRegistry()

    /**
     * 후보 모델마다 자기 서킷 브레이커를 가진 가드를 씌우는 함수.
     */
    @Bean
    fun guardedLlmModels(
        properties: LlmProperties,
        circuitBreakerRegistry: CircuitBreakerRegistry,
        providerHoldRegistry: ProviderHoldRegistry,
        jsonMapper: JsonMapper,
        metrics: LlmMetrics,
        clock: Clock
    ): List<GuardedLlmModel> {
        val clientSources = properties.candidateModels
            .map { it.provider }
            .distinct()
            .associateWith { provider -> clientSource(provider, properties) }

        // 같은 포트로 감싸 차단 장치를 씌운 후보 모델(Decorator)
        val guardedModels = properties.candidateModels.map { model ->
            val modelProperties = properties.modelOf(model)
            val prompting = PromptingLlmModel(
                client = MeteredLlmCompletionClient(
                    delegate = clientSources.getValue(model.provider)(model, modelProperties.timeout),
                    model = model,
                    inputBudget = modelProperties.inputBudget,
                    metrics = metrics
                ),
                jsonMapper = jsonMapper,
                model = model,
                inputBudget = modelProperties.inputBudget
            )
            if (model in properties.candidates(LlmUse.STORY_SUMMARY)) {
                prompting.requireStorySummaryFits()
            }

            GuardedLlmModel(
                delegate = prompting,
                model = model,
                billing = properties.providerOf(model).billing,
                circuitBreaker = circuitBreakerRegistry.circuitBreaker(model.qualifiedCode, model.qualifiedCode),
                cooldown = properties.guard.cooldown,
                hold = properties.guard.hold,
                providerHolds = providerHoldRegistry,
                clock = clock
            )
        }
        guardedModels.forEach { guarded ->
            metrics.registerModelBlocked(guarded.model) { guarded.blockReasons(Instant.now(clock)) }
        }

        return guardedModels
    }

    /**
     * 용도마다 설정된 후보를 순서대로 부르는 라우터를 만드는 함수.
     */
    @Bean
    fun llmProviderPort(
        properties: LlmProperties,
        guardedLlmModels: List<GuardedLlmModel>,
        metrics: LlmMetrics,
        clock: Clock
    ): LlmProviderPort {
        val meteredByModel = guardedLlmModels.associate { it.model to MeteredLlmModel(delegate = it, metrics = metrics) }
        val candidates = LlmUse.entries.associateWith { use -> properties.candidates(use).map(meteredByModel::getValue) }
        candidates.forEach { (use, models) ->
            models.forEach {
                metrics.registerCalls(it.model, use)
                metrics.registerUsage(it.model, use)
            }
            metrics.registerCandidatesAvailable(use) {
                val now = Instant.now(clock)
                models.count { it.isLikelyAvailable(now) }
            }
        }

        // 후보 여럿을 포트 하나로 묶는 라우터(Composite)
        return RoutingLlmProvider(candidates = candidates, clock = clock)
    }

    @Bean
    fun llmProviderAdminPort(
        guardedLlmModels: List<GuardedLlmModel>,
        clock: Clock
    ): LlmProviderAdminPort {
        return GuardedLlmModelAdmin(models = guardedLlmModels, clock = clock)
    }

    /**
     * 제공자의 API 규격에 맞는 전송 client의 생성 방법을 고르는 함수.
     */
    private fun clientSource(
        provider: LlmProvider,
        properties: LlmProperties
    ): (LlmModel, Duration) -> LlmCompletionClient {
        val providerProperties = properties.providers.getValue(provider)
        val settings = LlmConnectionSettings(
            baseUrl = providerProperties.baseUrl,
            apiKey = providerProperties.apiKey,
            connectTimeout = providerProperties.connectTimeout
        )

        // 규격마다 하나인 전송 client 구현(Strategy)
        return when (provider.api) {
            LlmApi.OPENAI_CHAT_COMPLETIONS -> OpenAiChatClientFactory(settings)::create
        }
    }
}
