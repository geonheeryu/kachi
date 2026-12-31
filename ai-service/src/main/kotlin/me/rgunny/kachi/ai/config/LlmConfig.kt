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

        // Decorator Pattern
        // PromptingLlmModel을 같은 포트 LlmProviderPort로 감싼다. GuardedLlmModel은 호출을 받으면 서킷·cooldown·hold를 검사하고
        // 통과하면 delegate에 그대로 넘긴다. 감싸인 쪽은 그 사실을 모르고, 라우터는 감싼 것을 같은 포트로 본다.
        // 그래서 차단 장치를 더하거나 빼도 PromptingLlmModel과 라우터는 바뀌지 않는다.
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

        // Composite Pattern
        // 같은 포트 LlmProviderPort를 구현하는 가드 여럿을 RoutingLlmProvider 하나로 묶고, 그 하나를 다시 같은 포트로 내보낸다.
        // application 서비스는 포트 하나를 부를 뿐 뒤에 후보가 몇 개인지 모른다.
        // 묶은 후보를 설정 순서대로 시도하는 failover는 RoutingLlmProvider의 정책이지 패턴의 일부가 아니다.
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

        // Strategy Pattern
        // LlmCompletionClient가 전략의 공통 계약이고, 규격마다 그것을 구현한 client가 구체 전략이다.
        // 어느 전략을 쓸지는 provider.api 하나로 여기서 고른다. PromptingLlmModel과 위 층은 계약만 보므로
        // 규격이 늘어도 바뀌지 않고, 새 LlmApi 상수에 분기가 빠지면 이 when이 컴파일에서 잡는다.
        return when (provider.api) {
            LlmApi.OPENAI_CHAT_COMPLETIONS -> OpenAiChatClientFactory(settings)::create
        }
    }
}
