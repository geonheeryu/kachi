package me.rgunny.kachi.ai.config

import io.github.resilience4j.circuitbreaker.CircuitBreakerConfig
import io.github.resilience4j.circuitbreaker.CircuitBreakerRegistry
import me.rgunny.kachi.ai.application.exception.LlmProviderException
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import java.time.Duration

/**
 * LLM 모델 호출에 적용할 서킷 브레이커와 registry 설정.
 */
@Configuration
class LlmCircuitBreakerConfig {

    @Bean
    fun llmCircuitBreakerRegistry(properties: LlmProperties): CircuitBreakerRegistry {
        val configs = properties.candidateModels.associate { model ->
            model.qualifiedCode to circuitBreakerConfig(properties.guard.circuitBreaker, properties.modelOf(model).slowAfter)
        }

        return CircuitBreakerRegistry.of(configs)
    }

    /**
     * 실제 호출에서 나온 일시 실패만 실패로 세는 서킷 브레이커 설정을 만드는 함수.
     */
    fun circuitBreakerConfig(
        properties: LlmCircuitBreakerProperties,
        slowCallDurationThreshold: Duration
    ): CircuitBreakerConfig {
        return CircuitBreakerConfig.custom()
            .slidingWindowType(CircuitBreakerConfig.SlidingWindowType.COUNT_BASED)
            .slidingWindowSize(properties.slidingWindowSize)
            .minimumNumberOfCalls(properties.minimumNumberOfCalls)
            .failureRateThreshold(properties.failureRateThreshold)
            .slowCallDurationThreshold(slowCallDurationThreshold)
            .slowCallRateThreshold(properties.slowCallRateThreshold)
            .waitDurationInOpenState(properties.waitDurationInOpenState)
            .permittedNumberOfCallsInHalfOpenState(properties.permittedNumberOfCallsInHalfOpenState)
            // 차단이 만든 실패 제외(가드가 집계 전에 던지지만 호출 순서에 기대지 않음)
            .recordException { it is LlmProviderException && it.failure.recordsInCircuit }
            .build()
    }
}
