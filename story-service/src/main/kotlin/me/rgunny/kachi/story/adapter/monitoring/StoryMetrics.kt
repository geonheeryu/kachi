package me.rgunny.kachi.story.adapter.monitoring

import io.micrometer.core.instrument.Counter
import io.micrometer.core.instrument.Gauge
import io.micrometer.core.instrument.MeterRegistry
import me.rgunny.kachi.story.application.port.inbound.assembly.model.AssembleStoryResult
import me.rgunny.kachi.story.application.port.inbound.close.model.CloseIdleStoriesResult
import me.rgunny.kachi.story.application.port.inbound.merge.model.MergeOpenStoriesResult
import me.rgunny.kachi.story.application.port.inbound.split.model.HandleSplitRequestResult
import me.rgunny.kachi.story.domain.AutoMergedLinkDecision
import me.rgunny.kachi.story.domain.JudgedLinkDecision
import me.rgunny.kachi.story.domain.LinkDecision
import me.rgunny.kachi.story.domain.NewStoryLinkDecision
import me.rgunny.kachi.story.domain.SplitRejectionReason
import me.rgunny.kachi.story.domain.inference.InferenceFailureCode
import me.rgunny.kachi.story.domain.inference.InferenceTarget
import org.springframework.stereotype.Component
import java.time.Duration

/**
 * 조립, 병합, 닫기, 자동 분리, 추론 호출 결과, 서킷 상태, DLT로 보낸 메시지를 [StoryMetricContract]대로 기록하는 recorder.
 *
 * 값 1로 처음 생긴 counter 시리즈의 첫 건은 Prometheus `increase()`가 세지 못한다.
 */
@Component
class StoryMetrics(
    private val registry: MeterRegistry
) {
    private val storyArticles = registry.summary(StoryMetricContract.ASSEMBLY_STORY_ARTICLES)
    private val assemblyDelay = registry.timer(StoryMetricContract.ASSEMBLY_DELAY)

    init {
        listOf(
            StoryMetricContract.ASSEMBLY_AUTO_MERGED,
            StoryMetricContract.ASSEMBLY_JUDGED_MERGED,
            StoryMetricContract.ASSEMBLY_JUDGED_NEW_STORY,
            StoryMetricContract.ASSEMBLY_NEW_STORY,
            StoryMetricContract.ASSEMBLY_REPLAYED,
            StoryMetricContract.ASSEMBLY_INVALID,
            StoryMetricContract.ASSEMBLY_FAILED
        ).forEach { assemblyCounter(it) }
        listOf(
            StoryMetricContract.MERGE_MERGED,
            StoryMetricContract.MERGE_CONFLICTED,
            StoryMetricContract.MERGE_INDEX_REASSIGN_FAILED
        ).forEach { mergeCounter(it) }
        listOf(
            StoryMetricContract.CLOSE_CLOSED,
            StoryMetricContract.CLOSE_CONFLICTED,
            StoryMetricContract.CLOSE_INDEX_DELETE_FAILED
        ).forEach { closeCounter(it) }
        listOf(
            StoryMetricContract.RUN_COMPLETED,
            StoryMetricContract.RUN_ALREADY_RUNNING,
            StoryMetricContract.RUN_LOCK_UNAVAILABLE,
            StoryMetricContract.RUN_ERROR
        ).forEach { result ->
            mergeRunCounter(result)
            closeRunCounter(result)
        }
        dltCounter(StoryMetricContract.DLT_ARTICLE)
    }

    /**
     * 기사 조립 결과 하나를 기록하는 함수.
     *
     * [delay]는 기사를 수집한 때부터 조립을 마친 때까지의 시간이다.
     * 재전달의 [delay]는 처음 조립한 때가 아니라 다시 받은 때까지의 시간이라 기록하지 않는다.
     * 두 시각은 다른 프로세스의 시계에서 오므로 [delay]가 음수일 수 있다.
     */
    fun recordAssembly(result: AssembleStoryResult, delay: Duration) {
        if (result.replayed) {
            assemblyCounter(StoryMetricContract.ASSEMBLY_REPLAYED).increment()
            return
        }

        assemblyCounter(assemblyResult(result.decision)).increment()
        assemblyDelay.record(delay.coerceAtLeast(Duration.ZERO))
        result.storyArticleCount?.let { storyArticles.record(it.toDouble()) }
    }

    fun recordInvalidAssemblyMessage() {
        assemblyCounter(StoryMetricContract.ASSEMBLY_INVALID).increment()
    }

    fun recordAssemblyFailure() {
        assemblyCounter(StoryMetricContract.ASSEMBLY_FAILED).increment()
    }

    /** 끝난 병합 실행과 그 실행이 처리한 쌍의 수를 기록하는 함수. */
    fun recordMerge(result: MergeOpenStoriesResult) {
        mergeRunCounter(StoryMetricContract.RUN_COMPLETED).increment()
        mergeCounter(StoryMetricContract.MERGE_MERGED).increment(result.mergedCount.toDouble())
        mergeCounter(StoryMetricContract.MERGE_CONFLICTED).increment(result.conflictedCount.toDouble())
        mergeCounter(StoryMetricContract.MERGE_INDEX_REASSIGN_FAILED).increment(result.indexReassignFailureCount.toDouble())
    }

    fun recordMergeAlreadyRunning() {
        mergeRunCounter(StoryMetricContract.RUN_ALREADY_RUNNING).increment()
    }

    fun recordMergeLockUnavailable() {
        mergeRunCounter(StoryMetricContract.RUN_LOCK_UNAVAILABLE).increment()
    }

    fun recordMergeError() {
        mergeRunCounter(StoryMetricContract.RUN_ERROR).increment()
    }

    /** 끝난 닫기 실행과 그 실행이 처리한 story 수를 기록하는 함수. */
    fun recordClose(result: CloseIdleStoriesResult) {
        closeRunCounter(StoryMetricContract.RUN_COMPLETED).increment()
        closeCounter(StoryMetricContract.CLOSE_CLOSED).increment(result.closedCount.toDouble())
        closeCounter(StoryMetricContract.CLOSE_CONFLICTED).increment(result.conflictedCount.toDouble())
        closeCounter(StoryMetricContract.CLOSE_INDEX_DELETE_FAILED).increment(result.indexDeleteFailureCount.toDouble())
    }

    fun recordCloseAlreadyRunning() {
        closeRunCounter(StoryMetricContract.RUN_ALREADY_RUNNING).increment()
    }

    fun recordCloseLockUnavailable() {
        closeRunCounter(StoryMetricContract.RUN_LOCK_UNAVAILABLE).increment()
    }

    fun recordCloseError() {
        closeRunCounter(StoryMetricContract.RUN_ERROR).increment()
    }

    /**
     * 분리 요청의 처리 결과와 DLT counter를 0으로 등록하는 함수.
     *
     * 분리 요청을 소비하지 않는 설정에서는 부르지 않는다.
     */
    fun registerSplitRequest() {
        splitCounter(StoryMetricContract.SPLIT_ACCEPTED, StoryMetricContract.SPLIT_REASON_NONE)
        splitCounter(StoryMetricContract.SPLIT_REPLAYED, StoryMetricContract.SPLIT_REASON_NONE)
        SplitRejectionReason.entries.forEach { splitCounter(StoryMetricContract.SPLIT_REJECTED, it.name) }
        dltCounter(StoryMetricContract.DLT_SPLIT_REQUEST)
    }

    fun recordAutoSplit(result: HandleSplitRequestResult) {
        if (result.replayed) {
            splitCounter(StoryMetricContract.SPLIT_REPLAYED, StoryMetricContract.SPLIT_REASON_NONE).increment()
            return
        }

        if (result.newStoryId != null) {
            splitCounter(StoryMetricContract.SPLIT_ACCEPTED, StoryMetricContract.SPLIT_REASON_NONE).increment()
        }
        result.rejectedArticleCounts.keys.forEach { reason ->
            splitCounter(StoryMetricContract.SPLIT_REJECTED, reason.name).increment()
        }
    }

    fun recordArticleDlt() {
        dltCounter(StoryMetricContract.DLT_ARTICLE).increment()
    }

    fun recordSplitRequestDlt() {
        dltCounter(StoryMetricContract.DLT_SPLIT_REQUEST).increment()
    }

    /** 추론 서버 역할 하나의 호출 결과 counter를 0으로 등록하는 함수. */
    fun registerInferenceCalls(target: InferenceTarget) {
        inferenceCallCounter(target, StoryMetricContract.CALL_SUCCESS, StoryMetricContract.CALL_FAILURE_CODE_NONE)
        InferenceFailureCode.entries.forEach { inferenceCallCounter(target, inferenceFailureResult(it), it.name) }
    }

    fun recordInferenceCallSucceeded(target: InferenceTarget, elapsed: Duration) {
        recordInferenceCall(
            target = target,
            result = StoryMetricContract.CALL_SUCCESS,
            failureCode = StoryMetricContract.CALL_FAILURE_CODE_NONE,
            elapsed = elapsed
        )
    }

    fun recordInferenceCallFailed(target: InferenceTarget, code: InferenceFailureCode, elapsed: Duration) {
        recordInferenceCall(
            target = target,
            result = inferenceFailureResult(code),
            failureCode = code.name,
            elapsed = elapsed
        )
    }

    /**
     * 추론 서버 역할 하나의 서킷 상태 gauge를 등록하는 함수.
     *
     * [open]은 scrape마다 불리므로 메모리의 상태만 읽어야 한다.
     */
    fun registerInferenceCircuit(target: InferenceTarget, open: () -> Boolean) {
        Gauge.builder(StoryMetricContract.INFERENCE_CIRCUIT_OPEN, open) { isOpen -> if (isOpen()) 1.0 else 0.0 }
            .tag(StoryMetricContract.TAG_TARGET, target.name)
            .strongReference(true)
            .register(registry)
    }

    private fun assemblyResult(decision: LinkDecision): String {
        return when (decision) {
            is AutoMergedLinkDecision -> StoryMetricContract.ASSEMBLY_AUTO_MERGED
            is JudgedLinkDecision -> if (decision.merged) {
                StoryMetricContract.ASSEMBLY_JUDGED_MERGED
            } else {
                StoryMetricContract.ASSEMBLY_JUDGED_NEW_STORY
            }
            is NewStoryLinkDecision -> StoryMetricContract.ASSEMBLY_NEW_STORY
        }
    }

    private fun inferenceFailureResult(code: InferenceFailureCode): String {
        if (code == InferenceFailureCode.INFERENCE_NOT_PERMITTED) {
            return StoryMetricContract.CALL_NOT_PERMITTED
        }

        return StoryMetricContract.CALL_FAILED
    }

    private fun assemblyCounter(result: String): Counter {
        return registry.counter(StoryMetricContract.ASSEMBLY, StoryMetricContract.TAG_RESULT, result)
    }

    private fun mergeCounter(result: String): Counter {
        return registry.counter(StoryMetricContract.MERGE, StoryMetricContract.TAG_RESULT, result)
    }

    private fun mergeRunCounter(result: String): Counter {
        return registry.counter(StoryMetricContract.MERGE_RUN, StoryMetricContract.TAG_RESULT, result)
    }

    private fun closeCounter(result: String): Counter {
        return registry.counter(StoryMetricContract.CLOSE, StoryMetricContract.TAG_RESULT, result)
    }

    private fun closeRunCounter(result: String): Counter {
        return registry.counter(StoryMetricContract.CLOSE_RUN, StoryMetricContract.TAG_RESULT, result)
    }

    private fun splitCounter(outcome: String, reason: String): Counter {
        return registry.counter(
            StoryMetricContract.SPLIT_AUTO,
            StoryMetricContract.TAG_OUTCOME, outcome,
            StoryMetricContract.TAG_REASON, reason
        )
    }

    private fun dltCounter(message: String): Counter {
        return registry.counter(StoryMetricContract.DLT, StoryMetricContract.TAG_MESSAGE, message)
    }

    private fun inferenceCallCounter(target: InferenceTarget, result: String, failureCode: String): Counter {
        return registry.counter(
            StoryMetricContract.INFERENCE_CALL,
            StoryMetricContract.TAG_TARGET, target.name,
            StoryMetricContract.TAG_RESULT, result,
            StoryMetricContract.TAG_FAILURE_CODE, failureCode
        )
    }

    private fun recordInferenceCall(target: InferenceTarget, result: String, failureCode: String, elapsed: Duration) {
        inferenceCallCounter(target, result, failureCode).increment()
        registry.timer(
            StoryMetricContract.INFERENCE_CALL_DURATION,
            StoryMetricContract.TAG_TARGET, target.name,
            StoryMetricContract.TAG_RESULT, result
        ).record(elapsed)
    }
}
