package me.rgunny.kachi.collector.adapter.outbound.news.naver

import kotlinx.coroutines.reactor.awaitSingle
import me.rgunny.kachi.collector.adapter.monitoring.CollectorMetrics
import me.rgunny.kachi.collector.application.port.outbound.news.model.CollectedArticle
import me.rgunny.kachi.collector.application.port.outbound.news.NewsProviderPort
import me.rgunny.kachi.collector.domain.CollectedKeyword
import me.rgunny.kachi.collector.domain.NewsSource
import org.springframework.web.reactive.function.client.WebClient
import me.rgunny.kachi.collector.adapter.outbound.news.HtmlText
import me.rgunny.kachi.collector.adapter.outbound.news.NewsProviderFailureClassifier
import java.net.URI
import java.time.Instant
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter

class NaverNewsSearchProvider(
    private val webClient: WebClient,
    private val settings: NaverNewsSettings,
    private val metrics: CollectorMetrics
) : NewsProviderPort {

    override val source: NewsSource = NewsSource.NAVER

    override suspend fun collect(keyword: CollectedKeyword): List<CollectedArticle> {
        return NewsProviderFailureClassifier.classifying(source) { fetchArticles(keyword) }
    }

    private suspend fun fetchArticles(keyword: CollectedKeyword): List<CollectedArticle> {
        // 1. Naver Search API 뉴스 검색 endpoint를 JSON으로 호출한다.
        val response = webClient.get()
            .uri { uriBuilder ->
                uriBuilder
                    .path(settings.newsSearchPath)
                    .queryParam("query", "{keyword}")
                    .queryParam("display", settings.display)
                    .queryParam("start", settings.start)
                    .queryParam("sort", settings.sort)
                    .build(keyword.value)
            }
            .header(NAVER_CLIENT_ID_HEADER, settings.clientId)
            .header(NAVER_CLIENT_SECRET_HEADER, settings.clientSecret)
            .retrieve()
            .bodyToMono(NaverNewsSearchResponse::class.java)
            .awaitSingle()

        // 2. 제외 목록에 있는 언론사의 item을 뺀다. 언론사 코드는 link에서만 읽는다.
        val receivedItems = response.items.orEmpty()
        val items = receivedItems.filterNot { isExcludedPress(it) }

        // 3. 제목·URL·발췌문·발행 시각 중 하나라도 없는 item은 adapter 안에서 제외한다. 도메인 News는 넷을 모두 요구한다.
        val articles = items.mapNotNull { toCollectedArticleOrNull(it) }

        // 4. 뺀 item 수를 이유별로 센다.
        metrics.recordExcludedPressItemsDropped(source, receivedItems.size - items.size)
        metrics.recordIncompleteItemsDropped(source, items.size - articles.size)
        return articles
    }

    private fun isExcludedPress(item: NaverNewsItem): Boolean {
        val pressCode = pressCodeOf(item.link.orEmpty()) ?: return false
        return pressCode in settings.excludedPressCodes
    }

    /**
     * Naver 뉴스 link에서 언론사 코드(oid)를 읽는 함수.
     *
     * link의 형식이 바뀌면 null이 되어 제외 목록이 적용되지 않는다.
     */
    private fun pressCodeOf(link: String): String? {
        val uri = runCatching { URI(link.trim()) }.getOrNull() ?: return null
        if (!NAVER_NEWS_HOST.equals(uri.host, ignoreCase = true)) return null

        return ARTICLE_PATH.matchEntire(uri.rawPath.orEmpty())?.groupValues?.get(1)
    }

    private fun toCollectedArticleOrNull(item: NaverNewsItem): CollectedArticle? {
        val title = HtmlText.toPlain(item.title.orEmpty())
        // 원문 URL(originallink)을 우선 저장하고, 없으면 Naver 뉴스 URL(link)을 사용한다.
        val url = item.originallink.orEmpty().ifBlank { item.link.orEmpty() }.trim()
        val excerpt = HtmlText.toPlain(item.description.orEmpty())
        val publishedAt = parsePublishedAt(item.pubDate.orEmpty()) ?: return null

        if (title.isBlank() || url.isBlank() || excerpt.isBlank()) {
            return null
        }

        return CollectedArticle(
            source = NewsSource.NAVER,
            title = title,
            excerpt = excerpt,
            url = url,
            language = LANGUAGE,
            publishedAt = publishedAt
        )
    }

    /**
     * Naver Search API pubDate를 Instant로 변환한다. 파싱할 수 없으면 null이고 그 item은 제외된다.
     */
    private fun parsePublishedAt(pubDate: String): Instant? {
        if (pubDate.isBlank()) return null

        return runCatching {
            ZonedDateTime.parse(pubDate, DateTimeFormatter.RFC_1123_DATE_TIME).toInstant()
        }.getOrNull()
    }

    private companion object {
        // Naver 뉴스 검색은 한국어 기사만 준다.
        private const val LANGUAGE = "ko"
        private const val NAVER_CLIENT_ID_HEADER = "X-Naver-Client-Id"
        private const val NAVER_CLIENT_SECRET_HEADER = "X-Naver-Client-Secret"

        // 언론사 코드를 path에 싣는 Naver 뉴스 host
        private const val NAVER_NEWS_HOST = "n.news.naver.com"

        // 언론사 코드(oid)와 기사 번호(aid)로 이루어진 기사 path
        private val ARTICLE_PATH = Regex("""^/mnews/article/(\d+)/(\d+)$""")
    }
}
