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
 *
 * - 전략 패턴: 후보 모델마다 그 제공자의 API 규격에 맞는 [LlmCompletionClient]를 만들어 [PromptingLlmModel]에 넣는다.
 *   전송은 규격마다 구현이 하나이고 프롬프트·파싱·검증은 규격을 모른다. 규격이 늘면 [clientSource]의 분기와 client가 하나씩 는다.
 * - 데코레이터 패턴: [PromptingLlmModel]을 같은 포트로 감싸는 [GuardedLlmModel]을 씌운다. 차단 정책이 바뀌어도 감싸인 쪽은 그대로다.
 *   호출 결과와 시간은 가드의 바깥에서 [MeteredLlmModel]이, token은 전송 client의 바깥에서 [MeteredLlmCompletionClient]가 기록한다.
 * - 컴포지트 패턴: 같은 포트의 후보 여럿을 묶는 [RoutingLlmProvider]를 호출 포트로 등록한다. 후보를 어떻게 쓰는지는
 *   용도마다 설정 순서대로 시도하는 순차 failover 정책이다. application 서비스는 후보가 몇 개인지, 어느 순서인지 모른다.
 *
 * 호출 경로와 운영 조회가 같은 차단 상태를 봐야 하므로 가드 목록을 빈으로 두고 양쪽이 주입받는다.
 */
@Configuration
class LlmConfig {

    /**
     * 제공자 보류는 계정의 상태라 같은 제공자의 가드들이 한 곳을 봐야 한다.
     */
    @Bean
    fun providerHoldRegistry(): ProviderHoldRegistry = ProviderHoldRegistry()

    /**
     * 후보 모델마다 자기 서킷 브레이커를 가진 가드를 씌우는 함수.
     *
     * 서킷 브레이커를 모델 단위로 두어야 한 모델의 장애가 나머지 모델의 호출을 막지 않고, slow call duration threshold도 그 모델의 값이 된다.
     * 연결 자원은 후보 제공자마다 한 번 만들고, 모델마다 응답 timeout만 따로 준다.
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
     * 제공자의 API 규격에 맞는 전송 전략을 고르고, 그 제공자의 모델과 응답 timeout으로 client를 만드는 함수를 돌려준다.
     *
     * 선택 키는 [LlmApi]이고 분기는 여기 한 곳뿐이다. 규격이 늘면 상수가 하나 늘고 이 `when`이 빠진 분기를 컴파일에서 잡는다.
     * 규격의 factory는 제공자의 연결 자원을 한 번 만들어 쥔다.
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
