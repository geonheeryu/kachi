package me.rgunny.kachi.ai.config

import java.time.Duration
import me.rgunny.kachi.ai.adapter.inbound.scheduler.StorySummaryWorkerSettings
import me.rgunny.kachi.ai.application.service.summary.SummaryWorkerPolicy
import me.rgunny.kachi.ai.domain.llm.LlmUse
import me.rgunny.kachi.ai.domain.llm.StorySummaryPrompt
import me.rgunny.kachi.ai.domain.story.SummaryRetryPolicy
import me.rgunny.kachi.ai.domain.story.SummaryRoundPolicy
import me.rgunny.kachi.ai.domain.story.SummarySchedulePolicy
import org.springframework.boot.autoconfigure.context.LifecycleProperties
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration

/**
 * story 요약 정책과 워커의 설정을 조립하는 설정.
 */
@Configuration
class StorySummaryConfig {

    @Bean
    fun summarySchedulePolicy(properties: StorySummaryProperties): SummarySchedulePolicy {
        return SummarySchedulePolicy(
            minNewArticles = properties.minNewArticles,
            minInterval = properties.minInterval,
            maxWait = properties.maxWait,
            firstMaxWait = properties.firstMaxWait
        )
    }

    @Bean
    fun summaryRoundPolicy(properties: StorySummaryProperties): SummaryRoundPolicy {
        require(properties.maxArticlesPerLlmCall <= StorySummaryPrompt.MAX_ARTICLES) {
            "${StorySummaryProperties.PREFIX}.max-articles-per-llm-call은 프롬프트의 상한 " +
                "${StorySummaryPrompt.MAX_ARTICLES} 이하여야 합니다: ${properties.maxArticlesPerLlmCall}"
        }

        return SummaryRoundPolicy(
            maxArticlesPerStep = properties.maxArticlesPerLlmCall,
            singleFailureThreshold = properties.exclusion.singleFailureThreshold,
            maxExclusionsPerRound = properties.exclusion.maxPerRound,
            maxConsecutiveRestarts = properties.maxConsecutiveRestarts
        )
    }

    /**
     * 워커가 story를 맡는 기준을 만드는 함수.
     *
     * 후보 모델을 차례로 부르므로 묶음 하나가 후보의 timeout을 모두 더한 만큼 걸릴 수 있다.
     * 맡은 시한이 그보다 짧으면 부르는 도중에 다른 워커가 같은 묶음을 또 부른다.
     */
    @Bean
    fun summaryWorkerPolicy(properties: StorySummaryProperties, llmProperties: LlmProperties): SummaryWorkerPolicy {
        val worker = properties.worker
        val longestStep = llmProperties.candidates(LlmUse.STORY_SUMMARY)
            .fold(Duration.ZERO) { total, model -> total.plus(llmProperties.modelOf(model).timeout) }
        requireLongerThan(longestStep, "claim-lease", worker.claimLease)
        requireLongerThan(longestStep, "max-claim-duration", worker.maxClaimDuration)

        return SummaryWorkerPolicy(
            claimLease = worker.claimLease,
            maxClaimDuration = worker.maxClaimDuration,
            maxStepsPerClaim = worker.maxStepsPerClaim,
            retry = SummaryRetryPolicy(baseDelay = worker.retry.baseDelay, maxDelay = worker.retry.maxDelay)
        )
    }

    /**
     * 워커의 실행 설정을 만드는 함수.
     *
     * 종료 유예가 Spring의 종료 단계 상한보다 길면 유예가 끝나기 전에 저장소 연결이 닫힌다.
     */
    @Bean
    fun storySummaryWorkerSettings(
        properties: StorySummaryProperties,
        lifecycleProperties: LifecycleProperties
    ): StorySummaryWorkerSettings {
        val worker = properties.worker
        require(worker.shutdownGrace < lifecycleProperties.timeoutPerShutdownPhase) {
            "${StorySummaryWorkerSettings.PREFIX}.shutdown-grace는 spring.lifecycle.timeout-per-shutdown-phase보다 짧아야 합니다: " +
                "${worker.shutdownGrace} >= ${lifecycleProperties.timeoutPerShutdownPhase}"
        }

        return StorySummaryWorkerSettings(
            pollDelay = worker.pollDelay,
            initialDelay = worker.initialDelay,
            concurrency = worker.concurrency,
            shutdownGrace = worker.shutdownGrace
        )
    }

    private fun requireLongerThan(longestStep: Duration, key: String, value: Duration) {
        require(value > longestStep) {
            "${StorySummaryWorkerSettings.PREFIX}.${key}는 STORY_SUMMARY 후보의 timeout을 모두 더한 값보다 길어야 합니다: $value <= $longestStep"
        }
    }
}
