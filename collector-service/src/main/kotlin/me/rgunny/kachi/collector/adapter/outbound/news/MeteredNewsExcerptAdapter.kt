package me.rgunny.kachi.collector.adapter.outbound.news

import kotlinx.coroutines.CancellationException
import me.rgunny.kachi.collector.adapter.monitoring.CollectorMetricContract
import me.rgunny.kachi.collector.adapter.monitoring.CollectorMetrics
import me.rgunny.kachi.collector.application.port.outbound.news.NewsExcerptPort
import me.rgunny.kachi.collector.domain.NewsExcerpt
import me.rgunny.kachi.collector.domain.NewsSource
import me.rgunny.kachi.collector.domain.NewsTitle

/**
 * 발췌문 조회의 결과를 [CollectorMetrics]로 세는 [NewsExcerptPort] Decorator.
 */
class MeteredNewsExcerptAdapter(
    private val delegate: NewsExcerptPort,
    private val metrics: CollectorMetrics
) : NewsExcerptPort {

    override val source: NewsSource = delegate.source

    init {
        metrics.registerExcerptLookupSeries(source)
    }

    override suspend fun findByTitle(title: NewsTitle): NewsExcerpt? {
        val excerpt = try {
            delegate.findByTitle(title)
        } catch (exception: CancellationException) {
            throw exception
        } catch (exception: Exception) {
            metrics.recordExcerptLookup(source, CollectorMetricContract.EXCERPT_FAILED)
            throw exception
        }
        metrics.recordExcerptLookup(
            source,
            if (excerpt == null) CollectorMetricContract.EXCERPT_NOT_FOUND else CollectorMetricContract.EXCERPT_FOUND
        )

        return excerpt
    }
}
