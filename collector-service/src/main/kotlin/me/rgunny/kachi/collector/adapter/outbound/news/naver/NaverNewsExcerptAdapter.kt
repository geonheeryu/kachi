package me.rgunny.kachi.collector.adapter.outbound.news.naver

import me.rgunny.kachi.collector.adapter.outbound.news.HtmlText
import me.rgunny.kachi.collector.adapter.outbound.news.NewsProviderFailureClassifier
import me.rgunny.kachi.collector.application.port.outbound.news.NewsExcerptPort
import me.rgunny.kachi.collector.domain.NewsExcerpt
import me.rgunny.kachi.collector.domain.NewsSource
import me.rgunny.kachi.collector.domain.NewsTitle

/**
 * 제목으로 Naver 뉴스를 검색해 발췌문을 찾는 출력 포트 구현.
 */
class NaverNewsExcerptAdapter(
    private val client: NaverNewsSearchClient,
    private val pressFilter: NaverPressFilter
) : NewsExcerptPort {

    override val source: NewsSource = NewsSource.NAVER

    override suspend fun findByTitle(title: NewsTitle): NewsExcerpt? {
        val items = NewsProviderFailureClassifier.classifying(source) {
            client.search(query = title.value, display = DISPLAY, start = START, sort = SORT_BY_RELEVANCE)
        }

        return items
            .filterNot { pressFilter.excludes(it) }
            .filter { ArticleTitleMatcher.matches(title.value, HtmlText.toPlain(it.title.orEmpty())) }
            .map { HtmlText.toPlain(it.description.orEmpty()) }
            .firstOrNull { it.isNotBlank() }
            ?.let { NewsExcerpt.of(it) }
    }

    private companion object {
        const val DISPLAY = 20
        const val START = 1
        const val SORT_BY_RELEVANCE = "sim"
    }
}
