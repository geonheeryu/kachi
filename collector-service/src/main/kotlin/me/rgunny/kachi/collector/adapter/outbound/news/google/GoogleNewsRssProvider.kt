package me.rgunny.kachi.collector.adapter.outbound.news.google

import kotlinx.coroutines.reactor.awaitSingle
import me.rgunny.kachi.collector.adapter.monitoring.CollectorMetrics
import me.rgunny.kachi.collector.adapter.outbound.news.HtmlText
import me.rgunny.kachi.collector.adapter.outbound.news.NewsProviderFailureClassifier
import me.rgunny.kachi.collector.application.port.outbound.news.model.CollectedArticle
import me.rgunny.kachi.collector.application.port.outbound.news.NewsProviderPort
import me.rgunny.kachi.collector.domain.CollectedKeyword
import me.rgunny.kachi.collector.domain.NewsSource
import org.springframework.web.reactive.function.client.WebClient
import org.w3c.dom.Element
import java.io.ByteArrayInputStream
import java.time.Instant
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import javax.xml.parsers.DocumentBuilderFactory

class GoogleNewsRssProvider(
    private val webClient: WebClient,
    private val settings: GoogleNewsSettings,
    private val metrics: CollectorMetrics
) : NewsProviderPort {

    override val source: NewsSource = NewsSource.GOOGLE

    override val providesExcerpt: Boolean = false

    override val maxRequestsPerRun: Int? = null

    override suspend fun collect(keyword: CollectedKeyword): List<CollectedArticle> {
        return NewsProviderFailureClassifier.classifying(source) { fetchArticles(keyword) }
    }

    private suspend fun fetchArticles(keyword: CollectedKeyword): List<CollectedArticle> {
        // 1. Google 전용 WebClient로 RSS endpoint를 호출하고, 응답 body를 String XML로 받는다.
        val xml = webClient.get()
            .uri { uriBuilder ->
                uriBuilder
                    .path(settings.rssSearchPath)
                    .queryParam("q", "{query}")
                    .queryParam("hl", settings.languageCode)
                    .queryParam("gl", settings.countryCode)
                    .queryParam("ceid", "${settings.countryCode}:${settings.languageCode}")
                    .build(searchQuery(keyword))
            }
            .retrieve()
            .bodyToMono(String::class.java)
            .awaitSingle()

        // 2. parseRss(xml)로 RSS item 목록을 만든다.
        val feed = parseRss(xml)

        // 3. 제목·URL·발췌문·발행 시각 중 하나라도 없는 item은 adapter 안에서 제외한다.
        val articles = feed.items.mapNotNull { toCollectedArticleOrNull(it) }

        // 4. parseRss와 변환에서 뺀 item 수를 센다.
        metrics.recordIncompleteItemsDropped(source, feed.itemCount - articles.size)
        return articles
    }

    private fun searchQuery(keyword: CollectedKeyword): String {
        // 시간 단위 올림(기간을 넘긴 기사는 수집 정책이 거름)
        val hours = settings.searchPeriod.plusHours(1).minusNanos(1).toHours()

        return "${keyword.value} when:${hours}h"
    }

    private fun parseRss(xml: String): GoogleRssFeed {
        // 1. 외부 entity와 DTD 로딩을 끈 parser를 만든다(XXE 방지).
        val factory = DocumentBuilderFactory.newInstance().apply {
            isNamespaceAware = false

            setFeature("http://apache.org/xml/features/disallow-doctype-decl", true)
            setFeature("http://xml.org/sax/features/external-general-entities", false)
            setFeature("http://xml.org/sax/features/external-parameter-entities", false)
            setFeature("http://apache.org/xml/features/nonvalidating/load-external-dtd", false)
            isXIncludeAware = false
            isExpandEntityReferences = false
        }

        // 2. XML 문자열을 Document로 파싱한다.
        val document = factory.newDocumentBuilder()
            .parse(ByteArrayInputStream(xml.toByteArray(Charsets.UTF_8)))

        // 3. <item> 노드를 순회하며 title/link/pubDate/source 값을 읽는다.
        val itemNodes = document.getElementsByTagName("item")
        val items = mutableListOf<GoogleRssItem>()

        for (index in 0 until itemNodes.length) {
            val item = itemNodes.item(index) as? Element ?: continue
            val title = item.textContentOf("title") ?: continue
            val link = item.textContentOf("link") ?: continue

            // 4. 필수값 title/link가 없으면 해당 item은 제외한다.
            if (title.isBlank() || link.isBlank()) continue

            items.add(
                GoogleRssItem(
                    title = title,
                    link = link,
                    description = item.textContentOf("description"),
                    pubDate = item.textContentOf("pubDate"),
                    sourceName = item.textContentOf("source")
                )
            )
        }

        return GoogleRssFeed(itemCount = itemNodes.length, items = items)
    }

    /**
     * Google RSS item을 수집 기사로 바꾸는 함수(제목·URL·발췌문·발행 시각 중 하나라도 없으면 null).
     */
    private fun toCollectedArticleOrNull(item: GoogleRssItem): CollectedArticle? {
        val title = item.titleWithoutPublisher()
        val url = item.link.trim()
        val excerpt = HtmlText.toPlain(item.description.orEmpty())
        val publishedAt = parsePublishedAt(item.pubDate) ?: return null

        if (title.isBlank() || url.isBlank() || excerpt.isBlank()) {
            return null
        }

        return CollectedArticle(
            source = NewsSource.GOOGLE,
            title = title,
            excerpt = excerpt,
            url = url,
            language = settings.languageCode,
            publishedAt = publishedAt
        )
    }

    /**
     * 제목 끝에 Google이 붙인 ` - 매체 이름`을 뗀 제목을 만드는 함수.
     */
    private fun GoogleRssItem.titleWithoutPublisher(): String {
        val publisher = sourceName?.trim() ?: return title.trim()

        return title.trim().removeSuffix(" - $publisher").trim()
    }

    /**
     * Google RSS pubDate를 Instant로 바꾸는 함수(값이 없거나 파싱할 수 없으면 null).
     */
    private fun parsePublishedAt(pubDate: String?): Instant? {
        if (pubDate.isNullOrBlank()) return null

        return runCatching {
            ZonedDateTime.parse(pubDate, DateTimeFormatter.RFC_1123_DATE_TIME).toInstant()
        }.getOrNull()
    }

    /**
     * 첫 번째 [tagName] 하위 노드의 텍스트를 앞뒤 공백 없이 읽는 함수(없으면 null).
     */
    private fun Element.textContentOf(tagName: String): String? {
        val nodes = getElementsByTagName(tagName)
        if (nodes.length == 0) return null
        return nodes.item(0).textContent?.trim()
    }

}
