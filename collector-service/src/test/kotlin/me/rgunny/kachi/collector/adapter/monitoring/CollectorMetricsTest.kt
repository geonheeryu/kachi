package me.rgunny.kachi.collector.adapter.monitoring

import io.micrometer.core.instrument.Counter
import io.micrometer.core.instrument.simple.SimpleMeterRegistry
import io.micrometer.prometheusmetrics.PrometheusConfig
import io.micrometer.prometheusmetrics.PrometheusMeterRegistry
import me.rgunny.kachi.collector.domain.CollectionRunStatus
import me.rgunny.kachi.collector.domain.NewsSource
import me.rgunny.kachi.collector.domain.ProviderFailureReason
import me.rgunny.kachi.collector.fixture.CollectorTestFixture
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import java.time.Duration
import kotlin.test.assertEquals
import kotlin.test.assertTrue

@DisplayName("CollectorMetrics")
class CollectorMetricsTest {

    private val elapsed: Duration = Duration.ofMillis(5)
    private val registry = SimpleMeterRegistry()
    private val metrics = CollectorMetrics(registry)

    @Test
    @DisplayName("끝난 실행의 결과와 provider별 조회·저장·중복·기한 초과 수를 기록한다")
    fun recordCompletedRun() {
        val result = CollectorTestFixture.collectionRunResult(
            status = CollectionRunStatus.PARTIALLY_FAILED,
            providerResults = listOf(
                CollectorTestFixture.providerRunResult(
                    source = NewsSource.NAVER,
                    fetchedCount = 9,
                    savedCount = 3,
                    duplicateCount = 2
                ),
                CollectorTestFixture.providerRunResult(source = NewsSource.GOOGLE)
            )
        )

        metrics.recordRunCompleted(result, elapsed)

        assertCounter(CollectorMetricContract.RUN, 1.0, "result", "partially_failed")
        assertTimerCount(CollectorMetricContract.RUN_DURATION, 1, "result", "partially_failed")
        assertCounter(CollectorMetricContract.ARTICLES, 9.0, "provider", "NAVER", "result", "fetched")
        assertCounter(CollectorMetricContract.ARTICLES, 3.0, "provider", "NAVER", "result", "saved")
        assertCounter(CollectorMetricContract.ARTICLES, 2.0, "provider", "NAVER", "result", "duplicated")
        assertCounter(CollectorMetricContract.ARTICLES, 4.0, "provider", "NAVER", "result", "expired")
        assertCounter(CollectorMetricContract.ARTICLES, 0.0, "provider", "GOOGLE", "result", "fetched")
    }

    @Test
    @DisplayName("실행 상태마다 정해진 result 값으로 기록하고 RUNNING은 error로 기록한다")
    fun mapRunStatusToResult() {
        val expected = mapOf(
            CollectionRunStatus.SUCCEEDED to "succeeded",
            CollectionRunStatus.PARTIALLY_FAILED to "partially_failed",
            CollectionRunStatus.FAILED to "failed",
            CollectionRunStatus.RUNNING to "error"
        )
        assertEquals(CollectionRunStatus.entries.toSet(), expected.keys)

        expected.forEach { (status, runResult) ->
            metrics.recordRunCompleted(CollectorTestFixture.collectionRunResult(status = status), elapsed)

            assertCounter(CollectorMetricContract.RUN, 1.0, "result", runResult)
            assertTimerCount(CollectorMetricContract.RUN_DURATION, 1, "result", runResult)
        }
    }

    @Test
    @DisplayName("건너뛴 실행, lock 확인 실패, 예외로 끝난 실행을 각각 기록한다")
    fun recordSkippedAndErroredRuns() {
        metrics.recordRunAlreadyRunning(elapsed)
        metrics.recordRunLockUnavailable(elapsed)
        metrics.recordRunError(elapsed)

        listOf("already_running", "lock_unavailable", "error").forEach { runResult ->
            assertCounter(CollectorMetricContract.RUN, 1.0, "result", runResult)
            assertTimerCount(CollectorMetricContract.RUN_DURATION, 1, "result", runResult)
        }
    }

    @Test
    @DisplayName("provider 호출의 성공을 기록한다")
    fun recordSuccessfulProviderCall() {
        metrics.recordProviderCallSucceeded(NewsSource.NAVER, elapsed)

        assertCounter(
            CollectorMetricContract.PROVIDER_CALL, 1.0,
            "provider", "NAVER", "result", "success", "failure_reason", "NONE"
        )
        assertTimerCount(CollectorMetricContract.PROVIDER_CALL_DURATION, 1, "provider", "NAVER", "result", "success")
    }

    @Test
    @DisplayName("provider 호출의 실패를 사유별로 기록하고 시간은 사유를 가르지 않는다")
    fun recordFailedProviderCalls() {
        ProviderFailureReason.entries.forEach { reason ->
            metrics.recordProviderCallFailed(NewsSource.NAVER, reason, elapsed)

            assertCounter(
                CollectorMetricContract.PROVIDER_CALL, 1.0,
                "provider", "NAVER", "result", "failed", "failure_reason", reason.name
            )
        }

        assertTimerCount(
            CollectorMetricContract.PROVIDER_CALL_DURATION, ProviderFailureReason.entries.size.toLong(),
            "provider", "NAVER", "result", "failed"
        )
    }

    @Test
    @DisplayName("adapter가 버린 item 수를 이유별로 더한다")
    fun recordDroppedItems() {
        metrics.recordIncompleteItemsDropped(NewsSource.NAVER, 2)
        metrics.recordIncompleteItemsDropped(NewsSource.NAVER, 0)
        metrics.recordIncompleteItemsDropped(NewsSource.NAVER, 1)
        metrics.recordExcludedPressItemsDropped(NewsSource.NAVER, 5)

        assertCounter(CollectorMetricContract.PROVIDER_ITEMS_DROPPED, 3.0, "provider", "NAVER", "reason", "incomplete")
        assertCounter(CollectorMetricContract.PROVIDER_ITEMS_DROPPED, 5.0, "provider", "NAVER", "reason", "excluded_press")
    }

    @Test
    @DisplayName("지표마다 계약의 tag key만 단다")
    fun exposeOnlyContractTagKeys() {
        recordEveryMeter(metrics)

        assertTagKeys(CollectorMetricContract.RUN, setOf("result"))
        assertTagKeys(CollectorMetricContract.RUN_DURATION, setOf("result"))
        assertTagKeys(CollectorMetricContract.ARTICLES, setOf("provider", "result"))
        assertTagKeys(CollectorMetricContract.PROVIDER_CALL, setOf("provider", "result", "failure_reason"))
        assertTagKeys(CollectorMetricContract.PROVIDER_CALL_DURATION, setOf("provider", "result"))
        assertTagKeys(CollectorMetricContract.PROVIDER_ITEMS_DROPPED, setOf("provider", "reason"))
    }

    @Test
    @DisplayName("Micrometer 이름을 Prometheus 이름으로 노출한다")
    fun exposePrometheusNames() {
        val prometheusRegistry = PrometheusMeterRegistry(PrometheusConfig.DEFAULT)
        recordEveryMeter(CollectorMetrics(prometheusRegistry))

        val samples = collectorSamples(prometheusRegistry)

        listOf(
            "kachi_collector_run_total",
            "kachi_collector_run_duration_seconds_count",
            "kachi_collector_articles_total",
            "kachi_collector_provider_call_total",
            "kachi_collector_provider_call_duration_seconds_count",
            "kachi_collector_provider_items_dropped_total"
        ).forEach { prometheusName ->
            assertTrue(samples.any { it.startsWith("$prometheusName{") }, "missing Prometheus metric: $prometheusName")
        }
    }

    @Test
    @DisplayName("생성될 때 실행 결과 시리즈 여섯만 값 0으로 등록한다")
    fun registerRunSeriesAtZero() {
        val prometheusRegistry = PrometheusMeterRegistry(PrometheusConfig.DEFAULT)

        CollectorMetrics(prometheusRegistry)

        assertEquals(
            listOf("already_running", "error", "failed", "lock_unavailable", "partially_failed", "succeeded")
                .map { "kachi_collector_run_total{result=\"$it\"} 0.0" },
            collectorSamples(prometheusRegistry).sorted()
        )
    }

    @Test
    @DisplayName("provider를 등록하면 기사 수, 호출 결과, 버린 item 시리즈가 값 0으로 생긴다")
    fun registerProviderSeriesAtZero() {
        val prometheusRegistry = PrometheusMeterRegistry(PrometheusConfig.DEFAULT)

        CollectorMetrics(prometheusRegistry).registerProviderSeries(NewsSource.GOOGLE)

        val articles = listOf("fetched", "saved", "duplicated", "expired")
            .map { "kachi_collector_articles_total{provider=\"GOOGLE\",result=\"$it\"} 0.0" }
        val failedCalls = ProviderFailureReason.entries.map {
            "kachi_collector_provider_call_total{failure_reason=\"$it\",provider=\"GOOGLE\",result=\"failed\"} 0.0"
        }
        val others = listOf(
            "kachi_collector_provider_call_total{failure_reason=\"NONE\",provider=\"GOOGLE\",result=\"success\"} 0.0",
            "kachi_collector_provider_items_dropped_total{provider=\"GOOGLE\",reason=\"incomplete\"} 0.0",
            "kachi_collector_provider_items_dropped_total{provider=\"GOOGLE\",reason=\"excluded_press\"} 0.0"
        )
        assertEquals(
            (articles + failedCalls + others).sorted(),
            collectorSamples(prometheusRegistry).filter { it.contains("provider=") }.sorted()
        )
    }

    @Test
    @DisplayName("기록해도 등록한 counter 시리즈가 늘지 않는다")
    fun recordOnRegisteredSeries() {
        NewsSource.entries.forEach(metrics::registerProviderSeries)
        val registered = counterIds()

        recordEveryMeter(metrics)

        assertEquals(registered, counterIds())
    }

    private fun recordEveryMeter(target: CollectorMetrics) {
        NewsSource.entries.forEach { source ->
            CollectionRunStatus.entries.forEach { status ->
                target.recordRunCompleted(
                    CollectorTestFixture.collectionRunResult(
                        status = status,
                        providerResults = listOf(
                            CollectorTestFixture.providerRunResult(
                                source = source,
                                fetchedCount = 2,
                                savedCount = 1,
                                duplicateCount = 1
                            )
                        )
                    ),
                    elapsed
                )
            }
            target.recordProviderCallSucceeded(source, elapsed)
            ProviderFailureReason.entries.forEach { reason -> target.recordProviderCallFailed(source, reason, elapsed) }
            target.recordIncompleteItemsDropped(source, 1)
            target.recordExcludedPressItemsDropped(source, 1)
        }
        target.recordRunAlreadyRunning(elapsed)
        target.recordRunLockUnavailable(elapsed)
        target.recordRunError(elapsed)
    }

    private fun counterIds(): Set<String> {
        return registry.meters
            .filterIsInstance<Counter>()
            .map { it.id.toString() }
            .toSet()
    }

    private fun collectorSamples(registry: PrometheusMeterRegistry): List<String> {
        return registry.scrape().lines().filter { it.startsWith("kachi_collector_") }
    }

    private fun assertCounter(name: String, expected: Double, vararg tags: String) {
        assertEquals(expected, registry.get(name).tags(*tags).counter().count())
    }

    private fun assertTimerCount(name: String, expected: Long, vararg tags: String) {
        assertEquals(expected, registry.get(name).tags(*tags).timer().count())
    }

    private fun assertTagKeys(name: String, expected: Set<String>) {
        val meters = registry.find(name).meters()
        assertTrue(meters.isNotEmpty(), "no meter: $name")
        meters.forEach { meter ->
            assertEquals(expected, meter.id.tags.map { it.key }.toSet())
        }
    }
}
