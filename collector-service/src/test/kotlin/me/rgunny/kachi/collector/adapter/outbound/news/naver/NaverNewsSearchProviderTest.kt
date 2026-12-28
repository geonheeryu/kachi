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
        connectTimeout = java.time.Duration.ofSeconds(2),
        responseTimeout = java.time.Duration.ofSeconds(5),
        readTimeout = java.time.Duration.ofSeconds(5),
        writeTimeout = java.time.Duration.ofSeconds(5),
        maxInMemorySize = 512 * 1024,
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

    private fun droppedCount(): Double {
        return registry.get(CollectorMetricContract.PROVIDER_ITEMS_DROPPED)
            .tags(
                CollectorMetricContract.TAG_PROVIDER, NewsSource.NAVER.name,
                CollectorMetricContract.TAG_REASON, CollectorMetricContract.DROP_INCOMPLETE
            )
            .counter()
            .count()
    }

    private fun providerOf(exchangeFunction: ExchangeFunction): NewsProviderPort {
        return NaverNewsConfig().naverNewsSearchProvider(
            naverNewsWebClient = WebClient.builder()
                .baseUrl(properties.baseUrl)
                .exchangeFunction(exchangeFunction)
                .build(),
            properties = properties,
            metrics = CollectorMetrics(registry)
        )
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
