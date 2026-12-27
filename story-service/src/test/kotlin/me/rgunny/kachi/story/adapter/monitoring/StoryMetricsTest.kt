package me.rgunny.kachi.story.adapter.monitoring

import io.micrometer.core.instrument.simple.SimpleMeterRegistry
import io.micrometer.prometheusmetrics.PrometheusConfig
import io.micrometer.prometheusmetrics.PrometheusMeterRegistry
import java.time.Duration
import java.util.concurrent.TimeUnit
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue
import me.rgunny.kachi.story.application.port.inbound.assembly.model.AssembleStoryResult
import me.rgunny.kachi.story.application.port.inbound.close.model.CloseIdleStoriesResult
import me.rgunny.kachi.story.application.port.inbound.merge.model.MergeOpenStoriesResult
import me.rgunny.kachi.story.application.port.inbound.split.model.HandleSplitRequestResult
import me.rgunny.kachi.story.domain.AutoMergedLinkDecision
import me.rgunny.kachi.story.domain.JudgedLinkDecision
import me.rgunny.kachi.story.domain.LinkDecision
import me.rgunny.kachi.story.domain.NewStoryLinkDecision
import me.rgunny.kachi.story.domain.SplitRejectionReason
import me.rgunny.kachi.story.domain.StoryJudge
import me.rgunny.kachi.story.domain.inference.InferenceFailureCode
import me.rgunny.kachi.story.domain.inference.InferenceTarget
import me.rgunny.kachi.story.fixture.StoryTestFixture.NEWS_ID
import me.rgunny.kachi.story.fixture.StoryTestFixture.NOW
import me.rgunny.kachi.story.fixture.StoryTestFixture.STORY_ID
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test

@DisplayName("StoryMetrics")
class StoryMetricsTest {

    private val elapsed: Duration = Duration.ofMillis(5)
    private val registry = SimpleMeterRegistry()
    private val metrics = StoryMetrics(registry)

    @Test
    @DisplayName("재전달이 아닌 조립은 판정 넷을 각각의 result로 센다")
    fun recordAssemblyDecisions() {
        metrics.recordAssembly(attached(AutoMergedLinkDecision(storyId = STORY_ID, similarity = 0.9)), DELAY)
        metrics.recordAssembly(attached(judged(merged = true)), DELAY)
        metrics.recordAssembly(attached(judged(merged = false)), DELAY)
        metrics.recordAssembly(attached(NewStoryLinkDecision(candidateStoryId = null, similarity = null)), DELAY)

        assertCounter(StoryMetricContract.ASSEMBLY, 1.0, "result", "auto_merged")
        assertCounter(StoryMetricContract.ASSEMBLY, 1.0, "result", "judged_merged")
        assertCounter(StoryMetricContract.ASSEMBLY, 1.0, "result", "judged_new_story")
        assertCounter(StoryMetricContract.ASSEMBLY, 1.0, "result", "new_story")
    }

    @Test
    @DisplayName("재전달은 판정과 무관하게 replayed로 세고 기사 수와 시간을 기록하지 않는다")
    fun recordReplayedRegardlessOfDecision() {
        metrics.recordAssembly(
            AssembleStoryResult(
                newsId = NEWS_ID,
                storyId = STORY_ID,
                decision = AutoMergedLinkDecision(storyId = STORY_ID, similarity = 0.9),
                replayed = true,
                storyArticleCount = null
            ),
            DELAY
        )

        assertCounter(StoryMetricContract.ASSEMBLY, 1.0, "result", "replayed")
        assertCounter(StoryMetricContract.ASSEMBLY, 0.0, "result", "auto_merged")
        assertEquals(0, registry.get(StoryMetricContract.ASSEMBLY_STORY_ARTICLES).summary().count())
        assertEquals(0, registry.get(StoryMetricContract.ASSEMBLY_DELAY).timer().count())
    }

    @Test
    @DisplayName("조립 뒤 story의 기사 수를 summary에 기록한다")
    fun recordStoryArticleCount() {
        listOf(1, 4, 9).forEach { count ->
            metrics.recordAssembly(attached(NewStoryLinkDecision(candidateStoryId = null, similarity = null), count), DELAY)
        }

        val summary = registry.get(StoryMetricContract.ASSEMBLY_STORY_ARTICLES).summary()
        assertEquals(3, summary.count())
        assertEquals(14.0, summary.totalAmount())
        assertEquals(9.0, summary.max())
    }

    @Test
    @DisplayName("수집에서 조립까지의 시간을 판정과 무관하게 timer 하나에 기록한다")
    fun recordAssemblyDelay() {
        metrics.recordAssembly(attached(AutoMergedLinkDecision(storyId = STORY_ID, similarity = 0.9)), Duration.ofSeconds(10))
        metrics.recordAssembly(attached(judged(merged = false)), Duration.ofSeconds(20))

        val timer = registry.get(StoryMetricContract.ASSEMBLY_DELAY).timer()
        assertEquals(2, timer.count())
        assertEquals(30.0, timer.totalTime(TimeUnit.SECONDS))
    }

    @Test
    @DisplayName("수집한 시각이 조립한 시각보다 늦으면 걸린 시간을 0으로 기록한다")
    fun recordZeroForNegativeAssemblyDelay() {
        metrics.recordAssembly(attached(AutoMergedLinkDecision(storyId = STORY_ID, similarity = 0.9)), Duration.ofSeconds(-3))

        val timer = registry.get(StoryMetricContract.ASSEMBLY_DELAY).timer()
        assertEquals(1, timer.count())
        assertEquals(0.0, timer.totalTime(TimeUnit.SECONDS))
    }

    @Test
    @DisplayName("읽을 수 없는 레코드와 재시도로 넘어가는 실패를 invalid와 failed로 센다")
    fun recordInvalidAndFailedAssembly() {
        metrics.recordInvalidAssemblyMessage()
        metrics.recordAssemblyFailure()

        assertCounter(StoryMetricContract.ASSEMBLY, 1.0, "result", "invalid")
        assertCounter(StoryMetricContract.ASSEMBLY, 1.0, "result", "failed")
    }

    @Test
    @DisplayName("병합 결과의 수를 result마다 더한다")
    fun recordMergeCounts() {
        metrics.recordMerge(
            MergeOpenStoriesResult(scannedCount = 10, mergedCount = 3, conflictedCount = 1, indexReassignFailureCount = 2)
        )

        assertCounter(StoryMetricContract.MERGE, 3.0, "result", "merged")
        assertCounter(StoryMetricContract.MERGE, 1.0, "result", "conflicted")
        assertCounter(StoryMetricContract.MERGE, 2.0, "result", "index_reassign_failed")
    }

    @Test
    @DisplayName("닫기 결과의 수를 result마다 더한다")
    fun recordCloseCounts() {
        metrics.recordClose(
            CloseIdleStoriesResult(threshold = NOW, closedCount = 3, conflictedCount = 1, indexDeleteFailureCount = 2)
        )

        assertCounter(StoryMetricContract.CLOSE, 3.0, "result", "closed")
        assertCounter(StoryMetricContract.CLOSE, 1.0, "result", "conflicted")
        assertCounter(StoryMetricContract.CLOSE, 2.0, "result", "index_delete_failed")
    }

    @Test
    @DisplayName("분리 요청 결과를 outcome과 reason으로 센다")
    fun recordAutoSplitOutcomes() {
        metrics.recordAutoSplit(
            HandleSplitRequestResult(
                newStoryId = STORY_ID,
                movedArticleCount = 2,
                rejectedArticleCounts = emptyMap(),
                replayed = false
            )
        )
        metrics.recordAutoSplit(
            HandleSplitRequestResult(
                newStoryId = null,
                movedArticleCount = 0,
                rejectedArticleCounts = mapOf(SplitRejectionReason.TOO_SIMILAR to 3, SplitRejectionReason.NOT_IN_STORY to 2),
                replayed = false
            )
        )
        metrics.recordAutoSplit(HandleSplitRequestResult.replayed())

        assertCounter(StoryMetricContract.SPLIT_AUTO, 1.0, "outcome", "accepted", "reason", "none")
        assertCounter(StoryMetricContract.SPLIT_AUTO, 1.0, "outcome", "rejected", "reason", "TOO_SIMILAR")
        assertCounter(StoryMetricContract.SPLIT_AUTO, 1.0, "outcome", "rejected", "reason", "NOT_IN_STORY")
        assertCounter(StoryMetricContract.SPLIT_AUTO, 1.0, "outcome", "replayed", "reason", "none")
        assertEquals(4, registry.find(StoryMetricContract.SPLIT_AUTO).counters().size)
    }

    @Test
    @DisplayName("DLT로 보낸 기사와 분리 요청을 따로 센다")
    fun recordDltByMessage() {
        metrics.recordArticleDlt()
        repeat(2) { metrics.recordSplitRequestDlt() }

        assertCounter(StoryMetricContract.DLT, 1.0, "message", "article")
        assertCounter(StoryMetricContract.DLT, 2.0, "message", "split_request")
    }

    @Test
    @DisplayName("추론 호출을 성공, 실패, 서킷이 막은 호출로 가르고 실패 코드를 tag로 단다")
    fun recordInferenceCalls() {
        metrics.recordInferenceCallSucceeded(InferenceTarget.EMBEDDING, elapsed)
        metrics.recordInferenceCallFailed(InferenceTarget.JUDGE, InferenceFailureCode.INFERENCE_TIMEOUT, elapsed)
        metrics.recordInferenceCallFailed(InferenceTarget.EMBEDDING, InferenceFailureCode.INFERENCE_NOT_PERMITTED, elapsed)

        assertCounter(
            StoryMetricContract.INFERENCE_CALL, 1.0,
            "target", "EMBEDDING", "result", "success", "failure_code", "NONE"
        )
        assertCounter(
            StoryMetricContract.INFERENCE_CALL, 1.0,
            "target", "JUDGE", "result", "failed", "failure_code", "INFERENCE_TIMEOUT"
        )
        assertCounter(
            StoryMetricContract.INFERENCE_CALL, 1.0,
            "target", "EMBEDDING", "result", "not_permitted", "failure_code", "INFERENCE_NOT_PERMITTED"
        )
        assertEquals(1, registry.get(StoryMetricContract.INFERENCE_CALL_DURATION).tags("target", "EMBEDDING", "result", "success").timer().count())
        assertEquals(1, registry.get(StoryMetricContract.INFERENCE_CALL_DURATION).tags("target", "JUDGE", "result", "failed").timer().count())
        assertEquals(1, registry.get(StoryMetricContract.INFERENCE_CALL_DURATION).tags("target", "EMBEDDING", "result", "not_permitted").timer().count())
    }

    @Test
    @DisplayName("서킷 gauge는 넘겨받은 함수가 참이면 1, 거짓이면 0이고 역할마다 따로 등록한다")
    fun exposeCircuitGauge() {
        var open = false
        metrics.registerInferenceCircuit(InferenceTarget.EMBEDDING) { open }

        val gauge = registry.get(StoryMetricContract.INFERENCE_CIRCUIT_OPEN).tags("target", "EMBEDDING").gauge()
        assertEquals(0.0, gauge.value())
        open = true
        assertEquals(1.0, gauge.value())
        open = false
        assertEquals(0.0, gauge.value())

        assertNull(registry.find(StoryMetricContract.INFERENCE_CIRCUIT_OPEN).tags("target", "JUDGE").gauge())
        metrics.registerInferenceCircuit(InferenceTarget.JUDGE) { true }
        assertEquals(1.0, registry.get(StoryMetricContract.INFERENCE_CIRCUIT_OPEN).tags("target", "JUDGE").gauge().value())
    }

    @Test
    @DisplayName("지표마다 계약의 tag key만 단다")
    fun exposeOnlyContractTagKeys() {
        recordAll(metrics)

        assertTagKeys(StoryMetricContract.ASSEMBLY, setOf("result"))
        assertTagKeys(StoryMetricContract.ASSEMBLY_STORY_ARTICLES, emptySet())
        assertTagKeys(StoryMetricContract.ASSEMBLY_DELAY, emptySet())
        assertTagKeys(StoryMetricContract.MERGE, setOf("result"))
        assertTagKeys(StoryMetricContract.MERGE_RUN, setOf("result"))
        assertTagKeys(StoryMetricContract.CLOSE, setOf("result"))
        assertTagKeys(StoryMetricContract.CLOSE_RUN, setOf("result"))
        assertTagKeys(StoryMetricContract.INFERENCE_CALL, setOf("target", "result", "failure_code"))
        assertTagKeys(StoryMetricContract.INFERENCE_CALL_DURATION, setOf("target", "result"))
        assertTagKeys(StoryMetricContract.INFERENCE_CIRCUIT_OPEN, setOf("target"))
        assertTagKeys(StoryMetricContract.SPLIT_AUTO, setOf("outcome", "reason"))
        assertTagKeys(StoryMetricContract.DLT, setOf("message"))
    }

    @Test
    @DisplayName("Micrometer 이름을 Prometheus 이름으로 노출한다")
    fun exposePrometheusNames() {
        val prometheusRegistry = PrometheusMeterRegistry(PrometheusConfig.DEFAULT)
        recordAll(StoryMetrics(prometheusRegistry))

        val scrape = prometheusRegistry.scrape()
        listOf(
            "kachi_story_assembly_total",
            "kachi_story_assembly_story_articles_count",
            "kachi_story_assembly_story_articles_max",
            "kachi_story_assembly_delay_seconds_count",
            "kachi_story_merge_total",
            "kachi_story_merge_run_total",
            "kachi_story_close_total",
            "kachi_story_close_run_total",
            "kachi_story_inference_call_total",
            "kachi_story_inference_call_duration_seconds_count",
            "kachi_story_inference_circuit_open",
            "kachi_story_split_auto_total",
            "kachi_story_dlt_total",
        ).forEach { prometheusName ->
            assertTrue(scrape.contains(prometheusName), "missing Prometheus metric: $prometheusName")
        }
    }

    @Test
    @DisplayName("생성 직후 조립, 병합, 닫기의 결과마다 counter가 0으로 있고 기사 DLT도 0으로 있으며 자동 분리, 분리 요청 DLT, 추론 호출은 없다")
    fun registerCountersAtConstruction() {
        assertEquals(
            setOf("auto_merged", "judged_merged", "judged_new_story", "new_story", "replayed", "invalid", "failed"),
            zeroResults(StoryMetricContract.ASSEMBLY)
        )
        assertEquals(setOf("merged", "conflicted", "index_reassign_failed"), zeroResults(StoryMetricContract.MERGE))
        assertEquals(setOf("closed", "conflicted", "index_delete_failed"), zeroResults(StoryMetricContract.CLOSE))
        val runResults = setOf("completed", "already_running", "lock_unavailable", "error")
        assertEquals(runResults, zeroResults(StoryMetricContract.MERGE_RUN))
        assertEquals(runResults, zeroResults(StoryMetricContract.CLOSE_RUN))
        assertCounter(StoryMetricContract.DLT, 0.0, "message", "article")
        assertNull(registry.find(StoryMetricContract.DLT).tags("message", "split_request").counter())
        assertNull(registry.find(StoryMetricContract.SPLIT_AUTO).counter())
        assertNull(registry.find(StoryMetricContract.INFERENCE_CALL).counter())
    }

    @Test
    @DisplayName("분리 요청 소비를 켜면 자동 분리의 결과와 분리 요청 DLT counter가 0으로 생긴다")
    fun registerSplitCounters() {
        metrics.registerSplitRequest()

        assertCounter(StoryMetricContract.SPLIT_AUTO, 0.0, "outcome", "accepted", "reason", "none")
        assertCounter(StoryMetricContract.DLT, 0.0, "message", "split_request")
    }

    private fun recordAll(target: StoryMetrics) {
        target.recordAssembly(attached(AutoMergedLinkDecision(storyId = STORY_ID, similarity = 0.9)), DELAY)
        target.recordInvalidAssemblyMessage()
        target.recordAssemblyFailure()
        target.recordMerge(
            MergeOpenStoriesResult(scannedCount = 2, mergedCount = 1, conflictedCount = 1, indexReassignFailureCount = 1)
        )
        target.recordClose(
            CloseIdleStoriesResult(threshold = NOW, closedCount = 1, conflictedCount = 1, indexDeleteFailureCount = 1)
        )
        target.recordAutoSplit(HandleSplitRequestResult.replayed())
        target.recordArticleDlt()
        target.recordSplitRequestDlt()
        target.recordInferenceCallSucceeded(InferenceTarget.EMBEDDING, elapsed)
        target.recordInferenceCallFailed(InferenceTarget.JUDGE, InferenceFailureCode.INFERENCE_TIMEOUT, elapsed)
        target.registerInferenceCircuit(InferenceTarget.EMBEDDING) { false }
    }

    private fun attached(decision: LinkDecision, storyArticleCount: Int = 2): AssembleStoryResult {
        return AssembleStoryResult(
            newsId = NEWS_ID,
            storyId = STORY_ID,
            decision = decision,
            replayed = false,
            storyArticleCount = storyArticleCount
        )
    }

    private fun judged(merged: Boolean): JudgedLinkDecision {
        return JudgedLinkDecision(
            candidateStoryId = STORY_ID,
            similarity = 0.7,
            judge = StoryJudge.BGE_RERANKER_V2_M3,
            judgeScore = if (merged) 0.8 else 0.1,
            merged = merged
        )
    }

    private fun assertCounter(name: String, expected: Double, vararg tags: String) {
        assertEquals(expected, registry.get(name).tags(*tags).counter().count())
    }

    private fun zeroResults(name: String): Set<String?> {
        return registry.get(name).counters().filter { it.count() == 0.0 }.map { it.id.getTag("result") }.toSet()
    }

    private fun assertTagKeys(name: String, expected: Set<String>) {
        val meters = registry.find(name).meters()
        assertTrue(meters.isNotEmpty(), "no meter: $name")
        meters.forEach { meter ->
            assertEquals(expected, meter.id.tags.map { it.key }.toSet(), meter.id.toString())
        }
    }

    private companion object {
        val DELAY: Duration = Duration.ofSeconds(42)
    }
}
