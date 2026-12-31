package me.rgunny.kachi.collector.application.service

import kotlinx.coroutines.CancellationException
import me.rgunny.kachi.collector.application.port.outbound.news.NewsExcerptPort
import me.rgunny.kachi.collector.domain.News
import org.slf4j.LoggerFactory

/**
 * 수집 실행 하나에서 제목과 매체 이름만 있는 발췌문을 제목이 같은 기사의 발췌문으로 바꾸는 객체(한 번 실패한 뒤에는 찾지 않음).
 */
class NewsExcerptFiller(
    private val newsExcerptPort: NewsExcerptPort?,
    private val budget: RequestBudget
) {
    private var failed = false

    /**
     * 저장하기 전의 [news]에 찾은 발췌문을 넣은 기사를 만드는 함수.
     */
    suspend fun fill(news: News): News {
        if (newsExcerptPort == null || failed || !budget.tryUse()) {
            return news
        }
        val excerpt = try {
            newsExcerptPort.findByTitle(news.title)
        } catch (exception: CancellationException) {
            throw exception
        } catch (exception: Exception) {
            failed = true
            log.warn(
                "News excerpt lookup failed, skipping the rest of this run: source={}, error={}",
                newsExcerptPort.source,
                exception.message
            )
            null
        } ?: return news

        return News.create(
            source = news.source,
            title = news.title,
            excerpt = excerpt,
            url = news.url,
            language = news.language,
            publishedAt = news.publishedAt,
            collectedAt = news.collectedAt,
            matchedKeywords = news.matchedKeywords
        )
    }

    private companion object {
        val log = LoggerFactory.getLogger(NewsExcerptFiller::class.java)
    }
}
