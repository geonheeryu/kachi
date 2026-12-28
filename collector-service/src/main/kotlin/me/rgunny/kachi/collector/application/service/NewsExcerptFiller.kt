package me.rgunny.kachi.collector.application.service

import kotlinx.coroutines.CancellationException
import me.rgunny.kachi.collector.application.port.outbound.news.NewsExcerptPort
import me.rgunny.kachi.collector.domain.News
import org.slf4j.LoggerFactory

/**
 * 제목과 매체 이름만 있는 발췌문을 제목이 같은 기사의 발췌문으로 바꾸는 객체.
 *
 * 수집 실행마다 새로 만든다.
 * 한 번 실패하면 그 실행에서는 더 찾지 않는다. 남은 기사마다 timeout을 기다리면 수집 실행이 그만큼 길어진다.
 */
class NewsExcerptFiller(
    private val newsExcerptPort: NewsExcerptPort?
) {
    private var failed = false

    /**
     * 저장하기 전의 [news]에 찾은 발췌문을 넣은 기사를 만드는 함수.
     *
     * 찾지 못하면 [news]를 그대로 돌려준다.
     */
    suspend fun fill(news: News): News {
        if (newsExcerptPort == null || failed) {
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
