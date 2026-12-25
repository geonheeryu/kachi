package me.rgunny.kachi.collector.adapter.outbound.news

import io.micrometer.core.instrument.simple.SimpleMeterRegistry
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import me.rgunny.kachi.collector.adapter.monitoring.CollectorMetricContract
import me.rgunny.kachi.collector.adapter.monitoring.CollectorMetrics
import me.rgunny.kachi.collector.application.exception.NewsProviderErrorCode
import me.rgunny.kachi.collector.application.exception.NewsProviderException
import me.rgunny.kachi.collector.application.port.outbound.news.model.CollectedArticle
import me.rgunny.kachi.collector.domain.CollectedKeyword
import me.rgunny.kachi.collector.domain.NewsSource
import me.rgunny.kachi.collector.fake.RecordingNewsProviderPort
import me.rgunny.kachi.collector.fixture.CollectorTestFixture
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertSame
import kotlin.test.assertTrue

@DisplayName("MeteredNewsProvider")
class MeteredNewsProviderTest {

    private val registry = SimpleMeterRegistry()
    private val metrics = CollectorMetrics(registry)
    private val keyword = CollectedKeyword.of("NVIDIA")
    private val delegate = RecordingNewsProviderPort(NewsSource.GOOGLE)
    private val provider = MeteredNewsProvider(delegate, metrics)

    @Test
    @DisplayName("생성될 때 delegate provider의 호출 결과 시리즈를 값 0으로 등록한다")
    fun registerSeriesOfDelegate() {
        assertCallCount(0.0, CollectorMetricContract.CALL_SUCCESS, CollectorMetricContract.CALL_FAILURE_REASON_NONE)
    }

    @Test
    @DisplayName("정상 반환한 호출을 성공으로 기록하고 같은 기사 목록을 돌려준다")
    fun recordSuccessfulCall() = runBlocking {
        val articles = listOf(article())
        delegate.articles = articles

        val collected = provider.collect(keyword)

        assertSame(articles, collected)
        assertCallCount(1.0, CollectorMetricContract.CALL_SUCCESS, CollectorMetricContract.CALL_FAILURE_REASON_NONE)
        assertEquals(
            1,
            registry.get(CollectorMetricContract.PROVIDER_CALL_DURATION)
                .tags(
                    CollectorMetricContract.TAG_PROVIDER, NewsSource.GOOGLE.name,
                    CollectorMetricContract.TAG_RESULT, CollectorMetricContract.CALL_SUCCESS
                )
                .timer()
                .count()
        )
    }

    @Test
    @DisplayName("NewsProviderException으로 끝난 호출을 그 예외의 사유로 기록하고 같은 예외를 던진다")
    fun recordClassifiedFailure() = runBlocking {
        val failure = NewsProviderException(
            source = NewsSource.GOOGLE,
            errorCode = NewsProviderErrorCode.RATE_LIMITED,
            detail = "429"
        )
        delegate.failure = failure

        val thrown = assertFailsWith<NewsProviderException> { provider.collect(keyword) }

        assertSame(failure, thrown)
        assertCallCount(1.0, CollectorMetricContract.CALL_FAILED, "RATE_LIMITED")
    }

    @Test
    @DisplayName("분류되지 않은 예외로 끝난 호출을 UNKNOWN으로 기록하고 같은 예외를 던진다")
    fun recordUnknownFailure() = runBlocking {
        val failure = IllegalStateException("분류되지 않은 실패")
        delegate.failure = failure

        val thrown = assertFailsWith<IllegalStateException> { provider.collect(keyword) }

        assertSame(failure, thrown)
        assertCallCount(1.0, CollectorMetricContract.CALL_FAILED, "UNKNOWN")
    }

    @Test
    @DisplayName("취소는 기록하지 않고 그대로 던진다")
    fun propagateCancellationWithoutRecording() = runBlocking {
        val cancellation = CancellationException("취소")
        delegate.failure = cancellation

        val thrown = assertFailsWith<CancellationException> { provider.collect(keyword) }

        assertSame(cancellation, thrown)
        assertEquals(0.0, registry.get(CollectorMetricContract.PROVIDER_CALL).counters().sumOf { it.count() })
        assertTrue(registry.find(CollectorMetricContract.PROVIDER_CALL_DURATION).meters().isEmpty())
    }

    @Test
    @DisplayName("source는 delegate의 source다")
    fun exposeSourceOfDelegate() {
        NewsSource.entries.forEach { source ->
            val provider = MeteredNewsProvider(RecordingNewsProviderPort(source), metrics)

            assertEquals(source, provider.source)
        }
    }

    private fun article(): CollectedArticle {
        return CollectedArticle(
            source = NewsSource.GOOGLE,
            title = "NVIDIA 실적 발표",
            excerpt = "엔비디아가 2분기 실적을 발표했다",
            url = "https://kachi.com/news/1",
            language = "ko",
            publishedAt = CollectorTestFixture.NOW
        )
    }

    private fun assertCallCount(expected: Double, result: String, failureReason: String) {
        assertEquals(
            expected,
            registry.get(CollectorMetricContract.PROVIDER_CALL)
                .tags(
                    CollectorMetricContract.TAG_PROVIDER, NewsSource.GOOGLE.name,
                    CollectorMetricContract.TAG_RESULT, result,
                    CollectorMetricContract.TAG_FAILURE_REASON, failureReason
                )
                .counter()
                .count()
        )
    }
}
