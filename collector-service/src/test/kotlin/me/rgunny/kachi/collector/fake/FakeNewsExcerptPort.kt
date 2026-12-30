package me.rgunny.kachi.collector.fake

import me.rgunny.kachi.collector.application.port.outbound.news.NewsExcerptPort
import me.rgunny.kachi.collector.domain.NewsExcerpt
import me.rgunny.kachi.collector.domain.NewsSource
import me.rgunny.kachi.collector.domain.NewsTitle

/**
 * [excerpts]에서 제목으로 발췌문을 찾고 조회한 제목을 보관하는 발췌문 조회 fake.
 *
 * [failure]를 걸면 그 실패를 던진다.
 */
class FakeNewsExcerptPort : NewsExcerptPort {

    override val source: NewsSource = NewsSource.NAVER
    val excerpts: MutableMap<String, String> = mutableMapOf()
    val requestedTitles: MutableList<String> = mutableListOf()
    var failure: Exception? = null

    override suspend fun findByTitle(title: NewsTitle): NewsExcerpt? {
        requestedTitles += title.value
        failure?.let { throw it }

        return excerpts[title.value]?.let { NewsExcerpt.of(it) }
    }
}
