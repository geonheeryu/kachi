package me.rgunny.kachi.ai.adapter.monitoring

import io.micrometer.core.instrument.Counter
import io.micrometer.core.instrument.MeterRegistry
import io.micrometer.core.instrument.Timer
import java.time.Duration
import java.time.Instant
import me.rgunny.kachi.ai.application.port.inbound.story.model.CreatedStorySummaryResult
import me.rgunny.kachi.ai.application.port.inbound.story.model.FailedStorySummaryResult
import me.rgunny.kachi.ai.application.port.inbound.story.model.SkippedStorySummaryResult
import me.rgunny.kachi.ai.application.port.inbound.story.model.StorySummarySkipReason
import me.rgunny.kachi.ai.application.port.inbound.story.model.SummarizeStoryResult
import me.rgunny.kachi.ai.domain.run.AiFailureReason
import me.rgunny.kachi.ai.domain.summary.StoryDevelopmentKind
import org.springframework.stereotype.Component

/**
 * story 요약의 결과, 만든 버전의 종류, 기사가 기다린 시간, 주기 실행의 결과를 [AiMetricContract]대로 기록하는 recorder.
 *
 * 값 1로 처음 생긴 counter 시리즈의 첫 건은 Prometheus `increase()`가 세지 못한다.
 */
@Component
class StorySummaryMetrics(
    private val registry: MeterRegistry
) {
    private val delayTimer: Timer = registry.timer(AiMetricContract.STORY_SUMMARY_DELAY)

    init {
        summaryCounter(AiMetricContract.SUMMARY_CREATED, AiMetricContract.SUMMARY_REASON_NONE)
        StorySummarySkipReason.entries.forEach { summaryCounter(AiMetricContract.SUMMARY_SKIPPED, it.name) }
        AiFailureReason.entries.forEach { summaryCounter(AiMetricContract.SUMMARY_FAILED, it.name) }

        StoryDevelopmentKind.entries.forEach { kind ->
            StoryDevelopmentKind.entries.forEach { judged -> versionCounter(kind, judged) }
        }

        RUN_RESULTS.forEach { runCounter(it) }
    }

    fun recordSummary(result: SummarizeStoryResult) {
        when (result) {
            is CreatedStorySummaryResult -> recordCreated(result)

            is SkippedStorySummaryResult ->
                summaryCounter(AiMetricContract.SUMMARY_SKIPPED, result.reason.name).increment()

            is FailedStorySummaryResult -> recordSummaryFailed(result.reason)
        }
    }

    fun recordSummaryFailed(reason: AiFailureReason) {
        summaryCounter(AiMetricContract.SUMMARY_FAILED, reason.name).increment()
    }

    /**
     * 끝까지 실행된 주기 요약 실행 하나를 세는 함수.
     *
     * [aborted]는 호출할 수 있는 모델이 없어 남은 story를 건너뛰었다는 뜻이다.
     */
    fun recordRunFinished(aborted: Boolean) {
        runCounter(if (aborted) AiMetricContract.RUN_ABORTED else AiMetricContract.RUN_COMPLETED).increment()
    }

    fun recordRunAlreadyRunning() {
        runCounter(AiMetricContract.RUN_ALREADY_RUNNING).increment()
    }

    fun recordRunLockUnavailable() {
        runCounter(AiMetricContract.RUN_LOCK_UNAVAILABLE).increment()
    }

    fun recordRunError() {
        runCounter(AiMetricContract.RUN_ERROR).increment()
    }

    private fun recordCreated(result: CreatedStorySummaryResult) {
        summaryCounter(AiMetricContract.SUMMARY_CREATED, AiMetricContract.SUMMARY_REASON_NONE).increment()
        versionCounter(kind = result.developmentKind, judged = result.judgedKind).increment()
        delayTimer.record(delayBetween(result.earliestAttachedAt, result.createdAt))
    }

    /**
     * 기사가 기다린 시간을 구하는 함수.
     *
     * 두 시각은 다른 프로세스의 시계에서 오므로 차이가 음수일 수 있다.
     */
    private fun delayBetween(attachedAt: Instant, createdAt: Instant): Duration {
        return Duration.between(attachedAt, createdAt).coerceAtLeast(Duration.ZERO)
    }

    private fun summaryCounter(result: String, reason: String): Counter {
        return registry.counter(
            AiMetricContract.STORY_SUMMARY,
            AiMetricContract.TAG_RESULT, result,
            AiMetricContract.TAG_REASON, reason
        )
    }

    private fun versionCounter(kind: StoryDevelopmentKind, judged: StoryDevelopmentKind): Counter {
        return registry.counter(
            AiMetricContract.STORY_SUMMARY_VERSIONS,
            AiMetricContract.TAG_KIND, kind.name,
            AiMetricContract.TAG_JUDGED, judged.name
        )
    }

    private fun runCounter(result: String): Counter {
        return registry.counter(AiMetricContract.STORY_SUMMARY_RUN, AiMetricContract.TAG_RESULT, result)
    }

    private companion object {
        val RUN_RESULTS = listOf(
            AiMetricContract.RUN_COMPLETED,
            AiMetricContract.RUN_ABORTED,
            AiMetricContract.RUN_ALREADY_RUNNING,
            AiMetricContract.RUN_LOCK_UNAVAILABLE,
            AiMetricContract.RUN_ERROR
        )
    }
}
