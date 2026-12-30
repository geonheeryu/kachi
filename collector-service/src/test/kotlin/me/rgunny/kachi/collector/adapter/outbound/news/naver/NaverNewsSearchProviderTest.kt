package me.rgunny.kachi.collector.adapter.outbound.news.naver

import io.micrometer.core.instrument.simple.SimpleMeterRegistry
import kotlinx.coroutines.runBlocking
import me.rgunny.kachi.collector.adapter.monitoring.CollectorMetricContract
import me.rgunny.kachi.collector.adapter.monitoring.CollectorMetrics
import me.rgunny.kachi.collector.application.exception.NewsProviderException
import me.rgunny.kachi.collector.application.port.outbound.news.NewsProviderPort
import me.rgunny.kachi.collector.domain.CollectedKeyword
import me.rgunny.kachi.collector.domain.NewsSource
import me.rgunny.kachi.collector.config.NaverNewsConfig
import me.rgunny.kachi.collector.config.NaverNewsProperties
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
import java.time.Instant
import kotlin.test.assertEquals

@DisplayName("NaverNewsSearchProvider")
class NaverNewsSearchProviderTest {

    private val properties = NaverNewsProperties(
        enabled = true,
        baseUrl = "https://openapi.naver.com",
        newsSearchPath = "/v1/search/news.json",
        clientId = "client-id",
        clientSecret = "client-secret",
        display = 100,
        start = 1,
        sort = "date",
        requestInterval = java.time.Duration.ofMillis(100),
        connectTimeout = java.time.Duration.ofSeconds(2),
        responseTimeout = java.time.Duration.ofSeconds(5),
        readTimeout = java.time.Duration.ofSeconds(5),
        writeTimeout = java.time.Duration.ofSeconds(5),
        maxInMemorySize = 512 * 1024,
        excludedPressCodes = listOf("077", "091"),
    )

    private val keyword = CollectedKeyword.of("NVIDIA")
    private val registry = SimpleMeterRegistry()

    @Nested
    @DisplayName("collect()")
    inner class Collect {

        @Test
        @DisplayName("Naver 뉴스 검색 JSON을 수집 기사 목록으로 변환한다")
        fun collectNaverNewsItems() = runBlocking {
            val exchange = CapturingExchangeFunction(
                """
                {
                  "total": 2,
                  "start": 1,
                  "display": 2,
                  "items": [
                    {
                      "title": "<b>NVIDIA</b> 실적 발표",
                      "originallink": "https://kachi.com/news/1",
                      "link": "https://n.news.naver.com/1",
                      "description": "<b>NVIDIA</b>가 &quot;실적&quot;을 발표했다",
                      "pubDate": "Wed, 27 May 2026 10:00:00 +0900"
                    },
                    {
                      "title": "TESLA 신제품 공개",
                      "originallink": "",
                      "link": "https://n.news.naver.com/2",
                      "description": "TESLA 뉴스",
                      "pubDate": "Wed, 27 May 2026 11:00:00 +0900"
                    }
                  ]
                }
                """.trimIndent()
            )
            val provider = providerOf(exchange)

            val articles = provider.collect(keyword)

            assertEquals(2, articles.size)
            assertEquals(NewsSource.NAVER, articles[0].source)
            assertEquals("NVIDIA 실적 발표", articles[0].title)
            assertEquals("https://kachi.com/news/1", articles[0].url)
            assertEquals(Instant.parse("2026-05-27T01:00:00Z"), articles[0].publishedAt)
            assertEquals("NVIDIA가 \"실적\"을 발표했다", articles[0].excerpt)
            assertEquals("ko", articles[0].language)
            assertEquals("https://n.news.naver.com/2", articles[1].url)

            val request = exchange.request
            assertEquals("client-id", request.headers().getFirst("X-Naver-Client-Id"))
            assertEquals("client-secret", request.headers().getFirst("X-Naver-Client-Secret"))
            assertEquals("/v1/search/news.json", request.url().path)
            assertEquals("query=NVIDIA&display=100&start=1&sort=date", request.url().query)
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
            val exchange = CapturingExchangeFunction("""{"items": []}""")

            providerOf(exchange).collect(CollectedKeyword.of(value))

            assertEquals("query=$encoded&display=100&start=1&sort=date", exchange.request.url().rawQuery)
        }

        @Test
        @DisplayName("title, URL, description 중 하나라도 비어 있는 item은 제외한다")
        fun skipItemsWithoutRequiredFields() = runBlocking {
            val provider = providerOf(
                CapturingExchangeFunction(
                    """
                    {
                      "items": [
                        {
                          "title": "NVIDIA 정상 뉴스",
                          "originallink": "https://kachi.com/news/1",
                          "link": "",
                          "description": "정상 설명",
                          "pubDate": "Wed, 27 May 2026 10:00:00 +0900"
                        },
                        {
                          "title": "",
                          "originallink": "https://kachi.com/news/2",
                          "link": "",
                          "description": "제목 없음",
                          "pubDate": "Wed, 27 May 2026 10:00:00 +0900"
                        },
                        {
                          "title": "NVIDIA URL 없음",
                          "originallink": "",
                          "link": "",
                          "description": "URL 없음",
                          "pubDate": "Wed, 27 May 2026 10:00:00 +0900"
                        },
                        {
                          "title": "NVIDIA 설명 없음",
                          "originallink": "https://kachi.com/news/4",
                          "link": "",
                          "description": "<b></b>",
                          "pubDate": "Wed, 27 May 2026 10:00:00 +0900"
                        }
                      ]
                    }
                    """.trimIndent()
                )
            )

            val articles = provider.collect(keyword)

            assertEquals(1, articles.size)
            assertEquals("NVIDIA 정상 뉴스", articles.first().title)
        }

        @Test
        @DisplayName("pubDate를 파싱할 수 없는 item은 제외한다")
        fun skipItemWhenPubDateCannotBeParsed() = runBlocking {
            val provider = providerOf(
                CapturingExchangeFunction(
                    """
                    {
                      "items": [
                        {
                          "title": "NVIDIA 날짜 형식 오류",
                          "originallink": "https://kachi.com/news/1",
                          "link": "",
                          "description": "설명",
                          "pubDate": "not-a-date"
                        }
                      ]
                    }
                    """.trimIndent()
                )
            )

            val articles = provider.collect(keyword)

            assertEquals(0, articles.size)
        }

        @Test
        @DisplayName("link의 언론사 코드가 제외 목록에 있는 item은 제외한다")
        fun skipItemsOfExcludedPress() = runBlocking {
            val provider = providerOf(
                CapturingExchangeFunction(
                    searchResponseOf(
                        "" to "https://n.news.naver.com/mnews/article/077/0001234567?sid=104",
                        "" to "https://n.news.naver.com/mnews/article/091/0001234567?sid=104",
                        "" to "https://n.news.naver.com/mnews/article/001/0001234567?sid=104"
                    )
                )
            )

            val articles = provider.collect(keyword)

            assertEquals(
                listOf("https://n.news.naver.com/mnews/article/001/0001234567?sid=104"),
                articles.map { it.url }
            )
            assertEquals(2.0, droppedCount(CollectorMetricContract.DROP_EXCLUDED_PRESS))
            assertEquals(0.0, droppedCount())
        }

        @Test
        @DisplayName("originallink가 있어도 link의 언론사 코드로 제외한다")
        fun skipExcludedPressItemWithOriginalLink() = runBlocking {
            val provider = providerOf(
                CapturingExchangeFunction(
                    searchResponseOf(
                        "https://press.example.com/news/1" to "https://n.news.naver.com/mnews/article/077/0001234567?sid=104",
                        "https://press.example.com/news/2" to "https://n.news.naver.com/mnews/article/001/0001234567?sid=104"
                    )
                )
            )

            val articles = provider.collect(keyword)

            assertEquals(listOf("https://press.example.com/news/2"), articles.map { it.url })
        }

        @Test
        @DisplayName("n.news.naver.com의 기사 path가 아닌 link는 언론사 코드 없이 통과시킨다")
        fun keepItemsWithoutPressCodeLink() = runBlocking {
            val provider = providerOf(
                CapturingExchangeFunction(
                    searchResponseOf(
                        "" to "https://m.sports.naver.com/article/077/0001234567",
                        "" to "https://n.news.naver.com/article/077/0001234567",
                        "" to "https://news.example.com/mnews/article/077/0001234567?sid=104"
                    )
                )
            )

            val articles = provider.collect(keyword)

            assertEquals(
                listOf(
                    "https://m.sports.naver.com/article/077/0001234567",
                    "https://n.news.naver.com/article/077/0001234567",
                    "https://news.example.com/mnews/article/077/0001234567?sid=104"
                ),
                articles.map { it.url }
            )
        }

        @Test
        @DisplayName("URI로 읽을 수 없는 link는 언론사 코드 없이 통과시킨다")
        fun keepItemWithMalformedLink() = runBlocking {
            val provider = providerOf(
                CapturingExchangeFunction(
                    searchResponseOf(
                        "https://press.example.com/news/1" to "https://n.news.naver.com/mnews/article/077/0001234567?q=a b"
                    )
                )
            )

            val articles = provider.collect(keyword)

            assertEquals(listOf("https://press.example.com/news/1"), articles.map { it.url })
        }

        @Test
        @DisplayName("제외 목록이 비면 어떤 언론사의 item도 제외하지 않는다")
        fun keepAllItemsWhenNoPressExcluded() = runBlocking {
            val provider = providerOf(
                CapturingExchangeFunction(
                    searchResponseOf(
                        "" to "https://n.news.naver.com/mnews/article/077/0001234567?sid=104"
                    )
                ),
                properties.copy(excludedPressCodes = emptyList())
            )

            val articles = provider.collect(keyword)

            assertEquals(
                listOf("https://n.news.naver.com/mnews/article/077/0001234567?sid=104"),
                articles.map { it.url }
            )
        }

        @Test
        @DisplayName("결손으로 뺀 item을 센다")
        fun countDroppedItems() = runBlocking {
            val provider = providerOf(
                CapturingExchangeFunction(
                    """
                    {
                      "items": [
                        {
                          "title": "",
                          "originallink": "https://kachi.com/news/1",
                          "link": "",
                          "description": "제목 없음",
                          "pubDate": "Wed, 27 May 2026 10:00:00 +0900"
                        },
                        {
                          "title": "NVIDIA 날짜 형식 오류",
                          "originallink": "https://kachi.com/news/2",
                          "link": "",
                          "description": "설명",
                          "pubDate": "not-a-date"
                        },
                        {
                          "title": "NVIDIA 정상 뉴스",
                          "originallink": "https://kachi.com/news/3",
                          "link": "",
                          "description": "설명",
                          "pubDate": "Wed, 27 May 2026 10:00:00 +0900"
                        }
                      ]
                    }
                    """.trimIndent()
                )
            )

            val articles = provider.collect(keyword)

            assertEquals(listOf("https://kachi.com/news/3"), articles.map { it.url })
            assertEquals(2.0, droppedCount())
        }

        @Test
        @DisplayName("호출이 실패하면 버린 item 수를 세지 않는다")
        fun countNothingWhenCallFails() {
            val provider = providerOf(
                ExchangeFunction {
                    Mono.just(ClientResponse.create(HttpStatus.INTERNAL_SERVER_ERROR).build())
                }
            )

            assertThrows<NewsProviderException> { runBlocking { provider.collect(keyword) } }

            assertEquals(0.0, droppedCount())
        }
    }

    private fun droppedCount(reason: String = CollectorMetricContract.DROP_INCOMPLETE): Double {
        return registry.get(CollectorMetricContract.PROVIDER_ITEMS_DROPPED)
            .tags(
                CollectorMetricContract.TAG_PROVIDER, NewsSource.NAVER.name,
                CollectorMetricContract.TAG_REASON, reason
            )
            .counter()
            .count()
    }

    private fun providerOf(
        exchangeFunction: ExchangeFunction,
        properties: NaverNewsProperties = this.properties
    ): NewsProviderPort {
        return NaverNewsConfig().naverNewsSearchProvider(
            naverNewsWebClient = WebClient.builder()
                .baseUrl(properties.baseUrl)
                .exchangeFunction(exchangeFunction)
                .build(),
            properties = properties,
            metrics = CollectorMetrics(registry)
        )
    }

    private fun searchResponseOf(vararg items: Pair<String, String>): String {
        return items.joinToString(separator = ",", prefix = "{\"items\": [", postfix = "]}") { (originallink, link) ->
            """
            {
              "title": "NVIDIA 뉴스",
              "originallink": "$originallink",
              "link": "$link",
              "description": "설명",
              "pubDate": "Wed, 27 May 2026 10:00:00 +0900"
            }
            """.trimIndent()
        }
    }

    private class CapturingExchangeFunction(
        private val body: String
    ) : ExchangeFunction {

        lateinit var request: ClientRequest

        override fun exchange(request: ClientRequest): Mono<ClientResponse> {
            this.request = request

            return Mono.just(
                ClientResponse.create(HttpStatus.OK)
                    .header("Content-Type", "application/json")
                    .body(body)
                    .build()
            )
        }
    }
}
