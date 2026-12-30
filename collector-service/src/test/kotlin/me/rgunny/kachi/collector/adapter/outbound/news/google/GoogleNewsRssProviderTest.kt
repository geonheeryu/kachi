package me.rgunny.kachi.collector.adapter.outbound.news.google

import io.micrometer.core.instrument.simple.SimpleMeterRegistry
import kotlinx.coroutines.runBlocking
import me.rgunny.kachi.collector.adapter.monitoring.CollectorMetricContract
import me.rgunny.kachi.collector.adapter.monitoring.CollectorMetrics
import me.rgunny.kachi.collector.application.exception.NewsProviderException
import me.rgunny.kachi.collector.application.port.outbound.news.NewsProviderPort
import me.rgunny.kachi.collector.domain.CollectedKeyword
import me.rgunny.kachi.collector.domain.NewsSource
import me.rgunny.kachi.collector.domain.ProviderFailureReason
import me.rgunny.kachi.collector.config.GoogleNewsConfig
import me.rgunny.kachi.collector.config.GoogleNewsProperties
import me.rgunny.kachi.collector.config.NewsCollectionProperties
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Nested
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.CsvSource
import org.springframework.http.HttpStatus
import org.springframework.web.reactive.function.client.ClientRequest
import org.springframework.web.reactive.function.client.ClientResponse
import org.springframework.web.reactive.function.client.ExchangeFunction
import org.springframework.web.reactive.function.client.WebClient
import reactor.core.publisher.Mono
import java.time.Duration
import java.time.Instant
import kotlin.test.assertEquals

@DisplayName("GoogleNewsRssProvider")
class GoogleNewsRssProviderTest {

    private val properties = GoogleNewsProperties(
        enabled = true,
        baseUrl = "https://news.google.com",
        rssSearchPath = "/rss/search",
        languageCode = "ko",
        countryCode = "KR",
        connectTimeout = java.time.Duration.ofSeconds(2),
        responseTimeout = java.time.Duration.ofSeconds(5),
        readTimeout = java.time.Duration.ofSeconds(5),
        writeTimeout = java.time.Duration.ofSeconds(5),
        maxInMemorySize = 512 * 1024,
    )

    private val keyword = CollectedKeyword.of("NVIDIA")
    private val registry = SimpleMeterRegistry()
    private val requestedQueries = mutableListOf<String>()

    @Nested
    @DisplayName("collect()")
    inner class Collect {

        @Test
        @DisplayName("Google RSS XML을 수집 기사 목록으로 변환한다")
        fun collectGoogleRssItems() = runBlocking {
            val provider = providerOf(
                """
                <rss>
                  <channel>
                    <item>
                      <title>NVIDIA 실적 발표</title>
                      <link>https://kachi.com/news/1</link>
                      <description>&lt;a href="https://kachi.com/news/1"&gt;NVIDIA 실적 발표&lt;/a&gt;&amp;nbsp;&amp;nbsp;&lt;font color="#6f6f6f"&gt;Kachi News&lt;/font&gt;</description>
                      <pubDate>Wed, 27 May 2026 10:00:00 GMT</pubDate>
                      <source>Kachi News</source>
                    </item>
                    <item>
                      <title>NVIDIA 신제품 공개</title>
                      <link>https://kachi.com/news/2</link>
                      <description>&lt;ol&gt;&lt;li&gt;&lt;a href="https://kachi.com/news/2"&gt;NVIDIA 신제품 공개&lt;/a&gt;&lt;/li&gt;&lt;li&gt;&lt;a href="https://kachi.com/news/3"&gt;엔비디아 신형 GPU&lt;/a&gt;&lt;/li&gt;&lt;/ol&gt;</description>
                      <pubDate>Wed, 27 May 2026 11:00:00 GMT</pubDate>
                      <source>Kachi News</source>
                    </item>
                  </channel>
                </rss>
                """.trimIndent()
            )

            val articles = provider.collect(keyword)

            assertEquals(2, articles.size)
            assertEquals(NewsSource.GOOGLE, articles[0].source)
            assertEquals("NVIDIA 실적 발표", articles[0].title)
            assertEquals("https://kachi.com/news/1", articles[0].url)
            assertEquals(Instant.parse("2026-05-27T10:00:00Z"), articles[0].publishedAt)
            assertEquals("NVIDIA 실적 발표 Kachi News", articles[0].excerpt)
            assertEquals("NVIDIA 신제품 공개엔비디아 신형 GPU", articles[1].excerpt)
            assertEquals("ko", articles[0].language)
        }

        @ParameterizedTest
        @CsvSource(
            "S&P 500, S%26P%20500",
            "C++, C%2B%2B",
            "50%, 50%25",
            "{TESLA}, %7BTESLA%7D"
        )
        @DisplayName("키워드의 특수 문자를 인코딩해 검색어 하나로 보낸다")
        fun encodeKeyword(value: String, encoded: String) = runBlocking {
            lateinit var request: ClientRequest
            val provider = GoogleNewsConfig().googleNewsRssProvider(
                googleNewsWebClient = WebClient.builder()
                    .baseUrl(properties.baseUrl)
                    .exchangeFunction {
                        request = it
                        Mono.just(ClientResponse.create(HttpStatus.OK).body("<rss><channel></channel></rss>").build())
                    }
                    .build(),
                properties = properties,
                newsCollectionProperties = NewsCollectionProperties(maxAge = Duration.ofHours(48)),
                metrics = CollectorMetrics(registry)
            )

            provider.collect(CollectedKeyword.of(value))

            assertEquals("q=$encoded%20when%3A48h&hl=ko&gl=KR&ceid=KR:ko", request.url().rawQuery)
        }

        @Test
        @DisplayName("검색어 끝에 저장할 기사의 기간을 시간 단위로 올림한 조건을 붙인다")
        fun appendSearchPeriodToQuery() = runBlocking {
            providerOf(EMPTY_FEED, maxAge = Duration.ofHours(48)).collect(CollectedKeyword.of("국제유가"))
            providerOf(EMPTY_FEED, maxAge = Duration.ofMinutes(90)).collect(CollectedKeyword.of("국제유가"))

            assertEquals(
                listOf("q=국제유가 when:48h&hl=ko&gl=KR&ceid=KR:ko", "q=국제유가 when:2h&hl=ko&gl=KR&ceid=KR:ko"),
                requestedQueries
            )
        }

        @Test
        @DisplayName("제목 끝의 매체 이름을 떼고, 매체 이름과 다른 끝은 남긴다")
        fun removePublisherFromTitle() = runBlocking {
            val provider = providerOf(
                """
                <rss>
                  <channel>
                    <item>
                      <title>NVIDIA 실적 발표 - Kachi News</title>
                      <link>https://kachi.com/news/1</link>
                      <description>설명</description>
                      <pubDate>Wed, 27 May 2026 10:00:00 GMT</pubDate>
                      <source>Kachi News</source>
                    </item>
                    <item>
                      <title>NVIDIA 실적 발표 - 매출 최대</title>
                      <link>https://kachi.com/news/2</link>
                      <description>설명</description>
                      <pubDate>Wed, 27 May 2026 10:00:00 GMT</pubDate>
                      <source>Kachi News</source>
                    </item>
                    <item>
                      <title>NVIDIA 신제품 공개 - Kachi News</title>
                      <link>https://kachi.com/news/3</link>
                      <description>설명</description>
                      <pubDate>Wed, 27 May 2026 10:00:00 GMT</pubDate>
                    </item>
                  </channel>
                </rss>
                """.trimIndent()
            )

            val articles = provider.collect(keyword)

            assertEquals(
                listOf("NVIDIA 실적 발표", "NVIDIA 실적 발표 - 매출 최대", "NVIDIA 신제품 공개 - Kachi News"),
                articles.map { it.title }
            )
        }

        @Test
        @DisplayName("title, link, description 중 하나라도 비어 있는 RSS item은 제외한다")
        fun skipItemsWithoutRequiredFields() = runBlocking {
            val provider = providerOf(
                """
                <rss>
                  <channel>
                    <item>
                      <title>NVIDIA 정상 뉴스</title>
                      <link>https://kachi.com/news/1</link>
                      <description>정상 설명</description>
                      <pubDate>Wed, 27 May 2026 10:00:00 GMT</pubDate>
                    </item>
                    <item>
                      <title></title>
                      <link>https://kachi.com/news/2</link>
                      <description>제목 없음</description>
                      <pubDate>Wed, 27 May 2026 10:00:00 GMT</pubDate>
                    </item>
                    <item>
                      <title>NVIDIA 링크 없음</title>
                      <description>링크 없음</description>
                      <pubDate>Wed, 27 May 2026 10:00:00 GMT</pubDate>
                    </item>
                    <item>
                      <title>NVIDIA 설명 없음</title>
                      <link>https://kachi.com/news/4</link>
                      <pubDate>Wed, 27 May 2026 10:00:00 GMT</pubDate>
                    </item>
                  </channel>
                </rss>
                """.trimIndent()
            )

            val articles = provider.collect(keyword)

            assertEquals(1, articles.size)
            assertEquals("NVIDIA 정상 뉴스", articles.first().title)
        }

        @Test
        @DisplayName("pubDate를 파싱할 수 없는 RSS item은 제외한다")
        fun skipItemWhenPubDateCannotBeParsed() = runBlocking {
            val provider = providerOf(
                """
                <rss>
                  <channel>
                    <item>
                      <title>NVIDIA 날짜 형식 오류</title>
                      <link>https://kachi.com/news/1</link>
                      <description>설명</description>
                      <pubDate>not-a-date</pubDate>
                    </item>
                  </channel>
                </rss>
                """.trimIndent()
            )

            val articles = provider.collect(keyword)

            assertEquals(0, articles.size)
        }

        @Test
        @DisplayName("429 응답은 RATE_LIMITED 사유의 NewsProviderException으로 던진다")
        fun throwRateLimitedOn429() {
            val provider = providerOf(xml = "", status = HttpStatus.TOO_MANY_REQUESTS)

            val thrown = assertThrows<NewsProviderException> { runBlocking { provider.collect(keyword) } }

            assertEquals(ProviderFailureReason.RATE_LIMITED, thrown.failureReason)
            assertEquals(NewsSource.GOOGLE, thrown.source)
        }

        @Test
        @DisplayName("XML로 읽을 수 없는 본문은 INVALID_RESPONSE 사유의 NewsProviderException으로 던진다")
        fun throwInvalidResponseOnMalformedXml() {
            val provider = providerOf("<rss><channel>")

            val thrown = assertThrows<NewsProviderException> { runBlocking { provider.collect(keyword) } }

            assertEquals(ProviderFailureReason.INVALID_RESPONSE, thrown.failureReason)
        }

        @Test
        @DisplayName("parseRss가 건너뛴 item과 변환에서 빠진 item을 결손으로 센다")
        fun countDroppedItems() = runBlocking {
            val provider = providerOf(
                """
                <rss>
                  <channel>
                    <item>
                      <link>https://kachi.com/news/1</link>
                      <description>제목 없음</description>
                      <pubDate>Wed, 27 May 2026 10:00:00 GMT</pubDate>
                    </item>
                    <item>
                      <title>NVIDIA 날짜 형식 오류</title>
                      <link>https://kachi.com/news/2</link>
                      <description>설명</description>
                      <pubDate>not-a-date</pubDate>
                    </item>
                    <item>
                      <title>NVIDIA 정상 뉴스</title>
                      <link>https://kachi.com/news/3</link>
                      <description>설명</description>
                      <pubDate>Wed, 27 May 2026 10:00:00 GMT</pubDate>
                    </item>
                  </channel>
                </rss>
                """.trimIndent()
            )

            val articles = provider.collect(keyword)

            assertEquals(listOf("https://kachi.com/news/3"), articles.map { it.url })
            assertEquals(2.0, droppedCount())
        }

        @Test
        @DisplayName("호출이 실패하면 버린 item 수를 세지 않는다")
        fun countNothingWhenCallFails() {
            val provider = providerOf(xml = "", status = HttpStatus.INTERNAL_SERVER_ERROR)

            assertThrows<NewsProviderException> { runBlocking { provider.collect(keyword) } }

            assertEquals(0.0, droppedCount())
        }
    }

    private fun droppedCount(): Double {
        return registry.get(CollectorMetricContract.PROVIDER_ITEMS_DROPPED)
            .tags(
                CollectorMetricContract.TAG_PROVIDER, NewsSource.GOOGLE.name,
                CollectorMetricContract.TAG_REASON, CollectorMetricContract.DROP_INCOMPLETE
            )
            .counter()
            .count()
    }

    private fun providerOf(
        xml: String,
        status: HttpStatus = HttpStatus.OK,
        maxAge: Duration = Duration.ofHours(48)
    ): NewsProviderPort {
        return GoogleNewsConfig().googleNewsRssProvider(
            googleNewsWebClient = webClientReturning(xml, status),
            properties = properties,
            newsCollectionProperties = NewsCollectionProperties(maxAge = maxAge),
            metrics = CollectorMetrics(registry)
        )
    }

    private fun webClientReturning(body: String, status: HttpStatus): WebClient {
        val exchangeFunction = ExchangeFunction { request ->
            requestedQueries += request.url().query
            Mono.just(
                ClientResponse.create(status)
                    .body(body)
                    .build()
            )
        }

        return WebClient.builder()
            .exchangeFunction(exchangeFunction)
            .build()
    }

    private companion object {
        const val EMPTY_FEED = "<rss><channel></channel></rss>"
    }
}
