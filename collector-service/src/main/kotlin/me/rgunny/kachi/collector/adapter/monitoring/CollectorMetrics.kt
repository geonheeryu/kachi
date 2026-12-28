package me.rgunny.kachi.collector.adapter.monitoring

import io.micrometer.core.instrument.Counter
import io.micrometer.core.instrument.MeterRegistry
import me.rgunny.kachi.collector.application.port.inbound.collection.model.CollectionRunResult
import me.rgunny.kachi.collector.application.port.inbound.collection.model.ProviderRunResult
import me.rgunny.kachi.collector.domain.CollectionRunStatus
import me.rgunny.kachi.collector.domain.NewsSource
import me.rgunny.kachi.collector.domain.ProviderFailureReason
import org.springframework.stereotype.Component
import java.time.Duration

/**
 * 수집 실행 결과, provider 호출 결과, adapter가 버린 item 수, 발췌문 조회 결과를 [CollectorMetricContract]대로 기록하는 recorder.
 *
 * 값 1로 처음 생긴 counter 시리즈의 첫 건은 Prometheus `increase()`가 세지 못한다.
 */
@Component
class CollectorMetrics(
    private val registry: MeterRegistry
) {

    init {
        RUN_RESULTS.forEach { runResult -> runCounter(runResult) }
    }

    /**
     * 켜진 provider 하나의 counter 시리즈를 값 0으로 등록하는 함수.
     */
    fun registerProviderSeries(source: NewsSource) {
        ARTICLE_RESULTS.forEach { articleResult -> articlesCounter(source, articleResult) }
        providerCallCounter(source, CollectorMetricContract.CALL_SUCCESS, CollectorMetricContract.CALL_FAILURE_REASON_NONE)
        ProviderFailureReason.entries.forEach { reason ->
            providerCallCounter(source, CollectorMetricContract.CALL_FAILED, reason.name)
        }
        DROP_REASONS.forEach { reason -> droppedItemsCounter(source, reason) }
    }

    /**
     * 발췌문을 찾는 provider의 counter 시리즈를 값 0으로 등록하는 함수.
     */
    fun registerExcerptLookupSeries(source: NewsSource) {
        EXCERPT_RESULTS.forEach { result -> excerptLookupCounter(source, result) }
    }

    fun recordRunCompleted(result: CollectionRunResult, elapsed: Duration) {
        recordRun(runResult(result.status), elapsed)
        result.providerResults.forEach { providerResult ->
            val source = providerResult.source
            articlesCounter(source, CollectorMetricContract.ARTICLES_FETCHED)
                .increment(providerResult.fetchedCount.toDouble())
            articlesCounter(source, CollectorMetricContract.ARTICLES_SAVED)
                .increment(providerResult.savedCount.toDouble())
            articlesCounter(source, CollectorMetricContract.ARTICLES_DUPLICATED)
                .increment(providerResult.duplicateCount.toDouble())
            articlesCounter(source, CollectorMetricContract.ARTICLES_EXPIRED)
                .increment(expiredCount(providerResult).toDouble())
        }
    }

    fun recordRunAlreadyRunning(elapsed: Duration) {
        recordRun(CollectorMetricContract.RUN_ALREADY_RUNNING, elapsed)
    }

    fun recordRunLockUnavailable(elapsed: Duration) {
        recordRun(CollectorMetricContract.RUN_LOCK_UNAVAILABLE, elapsed)
    }

    fun recordRunError(elapsed: Duration) {
        recordRun(CollectorMetricContract.RUN_ERROR, elapsed)
    }

    fun recordProviderCallSucceeded(source: NewsSource, elapsed: Duration) {
        recordProviderCall(
            source = source,
            result = CollectorMetricContract.CALL_SUCCESS,
            failureReason = CollectorMetricContract.CALL_FAILURE_REASON_NONE,
            elapsed = elapsed
        )
    }

    fun recordProviderCallFailed(source: NewsSource, reason: ProviderFailureReason, elapsed: Duration) {
        recordProviderCall(
            source = source,
            result = CollectorMetricContract.CALL_FAILED,
            failureReason = reason.name,
            elapsed = elapsed
        )
    }

    fun recordIncompleteItemsDropped(source: NewsSource, count: Int) {
        droppedItemsCounter(source, CollectorMetricContract.DROP_INCOMPLETE).increment(count.toDouble())
    }

    fun recordExcludedPressItemsDropped(source: NewsSource, count: Int) {
        droppedItemsCounter(source, CollectorMetricContract.DROP_EXCLUDED_PRESS).increment(count.toDouble())
    }

    fun recordExcerptLookup(source: NewsSource, result: String) {
        excerptLookupCounter(source, result).increment()
    }

    private fun runResult(status: CollectionRunStatus): String {
        return when (status) {
            CollectionRunStatus.SUCCEEDED -> CollectorMetricContract.RUN_SUCCEEDED
            CollectionRunStatus.PARTIALLY_FAILED -> CollectorMetricContract.RUN_PARTIALLY_FAILED
            CollectionRunStatus.FAILED -> CollectorMetricContract.RUN_FAILED
            // 끝난 실행에 올 수 없는 상태
            CollectionRunStatus.RUNNING -> CollectorMetricContract.RUN_ERROR
        }
    }

    private fun expiredCount(result: ProviderRunResult): Int {
        return result.fetchedCount - result.savedCount - result.duplicateCount
    }

    private fun recordRun(result: String, elapsed: Duration) {
        runCounter(result).increment()
        registry.timer(
            CollectorMetricContract.RUN_DURATION,
            CollectorMetricContract.TAG_RESULT, result
        ).record(elapsed)
    }

    private fun recordProviderCall(source: NewsSource, result: String, failureReason: String, elapsed: Duration) {
        providerCallCounter(source, result, failureReason).increment()
        registry.timer(
            CollectorMetricContract.PROVIDER_CALL_DURATION,
            CollectorMetricContract.TAG_PROVIDER, source.name,
            CollectorMetricContract.TAG_RESULT, result
        ).record(elapsed)
    }

    private fun runCounter(result: String): Counter {
        return registry.counter(
            CollectorMetricContract.RUN,
            CollectorMetricContract.TAG_RESULT, result
        )
    }

    private fun articlesCounter(source: NewsSource, result: String): Counter {
        return registry.counter(
            CollectorMetricContract.ARTICLES,
            CollectorMetricContract.TAG_PROVIDER, source.name,
            CollectorMetricContract.TAG_RESULT, result
        )
    }

    private fun providerCallCounter(source: NewsSource, result: String, failureReason: String): Counter {
        return registry.counter(
            CollectorMetricContract.PROVIDER_CALL,
            CollectorMetricContract.TAG_PROVIDER, source.name,
            CollectorMetricContract.TAG_RESULT, result,
            CollectorMetricContract.TAG_FAILURE_REASON, failureReason
        )
    }

    private fun droppedItemsCounter(source: NewsSource, reason: String): Counter {
        return registry.counter(
            CollectorMetricContract.PROVIDER_ITEMS_DROPPED,
            CollectorMetricContract.TAG_PROVIDER, source.name,
            CollectorMetricContract.TAG_REASON, reason
        )
    }

    private fun excerptLookupCounter(source: NewsSource, result: String): Counter {
        return registry.counter(
            CollectorMetricContract.EXCERPT_LOOKUP,
            CollectorMetricContract.TAG_PROVIDER, source.name,
            CollectorMetricContract.TAG_RESULT, result
        )
    }

    private companion object {
        val RUN_RESULTS = listOf(
            CollectorMetricContract.RUN_SUCCEEDED,
            CollectorMetricContract.RUN_PARTIALLY_FAILED,
            CollectorMetricContract.RUN_FAILED,
            CollectorMetricContract.RUN_ALREADY_RUNNING,
            CollectorMetricContract.RUN_LOCK_UNAVAILABLE,
            CollectorMetricContract.RUN_ERROR
        )
        val ARTICLE_RESULTS = listOf(
            CollectorMetricContract.ARTICLES_FETCHED,
            CollectorMetricContract.ARTICLES_SAVED,
            CollectorMetricContract.ARTICLES_DUPLICATED,
            CollectorMetricContract.ARTICLES_EXPIRED
        )
        val DROP_REASONS = listOf(
            CollectorMetricContract.DROP_INCOMPLETE,
            CollectorMetricContract.DROP_EXCLUDED_PRESS
        )
        val EXCERPT_RESULTS = listOf(
            CollectorMetricContract.EXCERPT_FOUND,
            CollectorMetricContract.EXCERPT_NOT_FOUND,
            CollectorMetricContract.EXCERPT_FAILED
        )
    }
}
