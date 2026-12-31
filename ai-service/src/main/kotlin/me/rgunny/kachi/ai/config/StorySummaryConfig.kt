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
