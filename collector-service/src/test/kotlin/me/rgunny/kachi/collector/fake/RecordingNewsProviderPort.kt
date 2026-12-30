package me.rgunny.kachi.collector.fake

import me.rgunny.kachi.collector.application.port.outbound.news.NewsProviderPort
import me.rgunny.kachi.collector.application.port.outbound.news.model.CollectedArticle
import me.rgunny.kachi.collector.domain.CollectedKeyword
import me.rgunny.kachi.collector.domain.NewsSource

/**
 * 받은 키워드를 보관하고 [articles]를 돌려주는 뉴스 provider fake.
 *
 * [failure]를 걸면 그 실패를 던진다.
 */
class RecordingNewsProviderPort(
    override val source: NewsSource
) : NewsProviderPort {
    override val providesExcerpt: Boolean = true
    override val maxRequestsPerRun: Int? = null
    var lastKeyword: CollectedKeyword? = null
    var articles: List<CollectedArticle> = emptyList()
    var failure: Exception? = null

    override suspend fun collect(keyword: CollectedKeyword): List<CollectedArticle> {
        lastKeyword = keyword
        failure?.let { throw it }
        return articles
    }
}
