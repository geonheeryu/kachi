package me.rgunny.kachi.collector.adapter.outbound.news

import kotlinx.coroutines.CancellationException
import me.rgunny.kachi.collector.adapter.monitoring.CollectorMetrics
import me.rgunny.kachi.collector.application.exception.NewsProviderException
import me.rgunny.kachi.collector.application.port.outbound.news.NewsProviderPort
import me.rgunny.kachi.collector.application.port.outbound.news.model.CollectedArticle
import me.rgunny.kachi.collector.domain.CollectedKeyword
import me.rgunny.kachi.collector.domain.NewsSource
import me.rgunny.kachi.collector.domain.ProviderFailureReason
import java.time.Duration

/**
 * provider 호출의 결과와 시간을 [CollectorMetrics]로 기록하는 [NewsProviderPort] Decorator.
 */
class MeteredNewsProvider(
    private val delegate: NewsProviderPort,
    private val metrics: CollectorMetrics
) : NewsProviderPort {

    override val source: NewsSource = delegate.source

    override val providesExcerpt: Boolean = delegate.providesExcerpt

    override val maxRequestsPerRun: Int? = delegate.maxRequestsPerRun

    init {
        metrics.registerProviderSeries(source)
    }

    override suspend fun collect(keyword: CollectedKeyword): List<CollectedArticle> {
        val startedAt = System.nanoTime()
        return try {
            val articles = delegate.collect(keyword)
            metrics.recordProviderCallSucceeded(source, elapsed(startedAt))
            articles
        } catch (exception: CancellationException) {
            throw exception
        } catch (exception: NewsProviderException) {
            metrics.recordProviderCallFailed(source, exception.failureReason, elapsed(startedAt))
            throw exception
        } catch (exception: Exception) {
            metrics.recordProviderCallFailed(source, ProviderFailureReason.UNKNOWN, elapsed(startedAt))
            throw exception
        }
    }

    private fun elapsed(startedAt: Long): Duration {
        return Duration.ofNanos(System.nanoTime() - startedAt)
    }
}
