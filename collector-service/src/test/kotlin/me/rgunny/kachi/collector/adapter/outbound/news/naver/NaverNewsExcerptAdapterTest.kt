package me.rgunny.kachi.collector.adapter.outbound.news.naver

import io.micrometer.core.instrument.simple.SimpleMeterRegistry
import kotlinx.coroutines.runBlocking
import me.rgunny.kachi.collector.adapter.monitoring.CollectorMetricContract
import me.rgunny.kachi.collector.adapter.monitoring.CollectorMetrics
import me.rgunny.kachi.collector.application.exception.NewsProviderException
import me.rgunny.kachi.collector.application.port.outbound.news.NewsExcerptPort
import me.rgunny.kachi.collector.config.NaverNewsConfig
import me.rgunny.kachi.collector.domain.NewsSource
import me.rgunny.kachi.collector.domain.NewsTitle
import me.rgunny.kachi.collector.domain.ProviderFailureReason
import me.rgunny.kachi.collector.fixture.CollectorTestFixture
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Nested
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import org.springframework.http.HttpStatus
import org.springframework.web.reactive.function.client.ClientRequest
import org.springframework.web.reactive.function.client.ClientResponse
import org.springframework.web.reactive.function.client.WebClient
import reactor.core.publisher.Mono
import kotlin.test.assertEquals
import kotlin.test.assertNull

@DisplayName("NaverNewsExcerptAdapter")
class NaverNewsExcerptAdapterTest {

    private val registry = SimpleMeterRegistry()
    private val title = NewsTitle.of("이란, 호르무즈 봉쇄 경고")
    private lateinit var request: ClientRequest

    @Nested
    @DisplayName("findByTitle()")
    inner class FindByTitle {

        @Test
        @DisplayName("제목으로 관련도순 20건을 검색해 제목이 같은 기사의 발췌문을 돌려준다")
        fun findExcerptOfSameTitle() = runBlocking {
            val port = portOf(
                """
                {
                  "items": [
                    { "title": "<b>이란</b> 원유 수출", "description": "다른 기사" },
                    { "title": "<b>이란</b>, <b>호르무즈</b> 봉쇄 경고", "description": "<b>이란</b>이 해협을 막겠다고 밝혔다" }
                  ]
                }
                """.trimIndent()
            )

            val excerpt = port.findByTitle(title)

            assertEquals("이란이 해협을 막겠다고 밝혔다", excerpt?.value)
            assertEquals("query=이란, 호르무즈 봉쇄 경고&display=20&start=1&sort=sim", request.url().query)
            assertEquals("client-id", request.headers().getFirst("X-Naver-Client-Id"))
            assertEquals("client-secret", request.headers().getFirst("X-Naver-Client-Secret"))
            assertEquals(1.0, lookups(CollectorMetricContract.EXCERPT_FOUND))
        }

        @Test
        @DisplayName("제목이 같은 기사가 없으면 null이다")
        fun returnNullWithoutSameTitle() = runBlocking {
            val port = portOf("""{ "items": [{ "title": "이란 원유 수출", "description": "다른 기사" }] }""")

            assertNull(port.findByTitle(title))

            assertEquals(1.0, lookups(CollectorMetricContract.EXCERPT_NOT_FOUND))
        }

        @Test
        @DisplayName("제목이 같아도 발췌문이 비어 있으면 null이다")
        fun returnNullWithoutDescription() = runBlocking {
            val port = portOf("""{ "items": [{ "title": "이란, 호르무즈 봉쇄 경고", "description": "<b></b>" }] }""")

            assertNull(port.findByTitle(title))
        }

        @Test
        @DisplayName("제목이 같아도 제외한 언론사의 기사면 건너뛰고 다음 기사의 발췌문을 돌려준다")
        fun skipExcludedPress() = runBlocking {
            val port = portOf(
                """
                {
                  "items": [
                    { "title": "이란, 호르무즈 봉쇄 경고", "link": "https://n.news.naver.com/mnews/article/077/0000000001", "description": "사진 설명" },
                    { "title": "이란, 호르무즈 봉쇄 경고", "link": "https://n.news.naver.com/mnews/article/001/0000000002", "description": "이란이 해협을 막겠다고 밝혔다" }
                  ]
                }
                """.trimIndent()
            )

            assertEquals("이란이 해협을 막겠다고 밝혔다", port.findByTitle(title)?.value)
        }

        @Test
        @DisplayName("429 응답이면 RATE_LIMITED 사유로 던진다")
        fun throwWhenRateLimited() {
            val port = portOf("{}", HttpStatus.TOO_MANY_REQUESTS)

            val thrown = assertThrows<NewsProviderException> { runBlocking { port.findByTitle(title) } }

            assertEquals(ProviderFailureReason.RATE_LIMITED, thrown.failureReason)
            assertEquals(1.0, lookups(CollectorMetricContract.EXCERPT_FAILED))
        }
    }

    private fun lookups(result: String): Double {
        return registry.get(CollectorMetricContract.EXCERPT_LOOKUP)
            .tags(
                CollectorMetricContract.TAG_PROVIDER, NewsSource.NAVER.name,
                CollectorMetricContract.TAG_RESULT, result
            )
            .counter()
            .count()
    }

    private fun portOf(body: String, status: HttpStatus = HttpStatus.OK): NewsExcerptPort {
        val webClient = WebClient.builder()
            .baseUrl("https://openapi.naver.com")
            .exchangeFunction {
                request = it
                Mono.just(ClientResponse.create(status).header("Content-Type", "application/json").body(body).build())
            }
            .build()
        val client = NaverNewsSearchClient(
            webClient = webClient,
            newsSearchPath = "/v1/search/news.json",
            clientId = "client-id",
            clientSecret = "client-secret"
        )

        return NaverNewsConfig().naverNewsExcerptAdapter(
            naverNewsSearchClient = client,
            properties = CollectorTestFixture.naverNewsProperties(),
            metrics = CollectorMetrics(registry)
        )
    }
}
