package me.rgunny.kachi.collector.adapter.inbound.web

import me.rgunny.kachi.collector.adapter.inbound.web.response.ErrorCode
import me.rgunny.kachi.collector.application.exception.NewsProviderErrorCode
import me.rgunny.kachi.collector.application.exception.NewsProviderException
import me.rgunny.kachi.collector.application.port.outbound.news.model.CollectedArticle
import me.rgunny.kachi.collector.config.ApiVersionConfig
import me.rgunny.kachi.collector.domain.CollectedKeyword
import me.rgunny.kachi.collector.domain.NewsSource
import me.rgunny.kachi.collector.fake.RecordingNewsProviderPort
import me.rgunny.kachi.collector.fixture.CollectorTestFixture
import me.rgunny.kachi.collector.support.JsonBody
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.EnumSource
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.security.oauth2.server.resource.autoconfigure.reactive.ReactiveOAuth2ResourceServerAutoConfiguration
import org.springframework.boot.test.context.TestConfiguration
import org.springframework.boot.webflux.test.autoconfigure.WebFluxTest
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Import
import org.springframework.http.HttpStatus
import org.springframework.test.web.reactive.server.WebTestClient
import tools.jackson.databind.JsonNode
import kotlin.test.assertEquals
import kotlin.test.assertTrue

@WebFluxTest(
    controllers = [NewsProviderHealthAdminController::class],
    excludeAutoConfiguration = [ReactiveOAuth2ResourceServerAutoConfiguration::class]
)
@Import(ApiVersionConfig::class, NewsProviderHealthAdminControllerTest.TestBeans::class)
@DisplayName("NewsProviderHealthAdminController")
class NewsProviderHealthAdminControllerTest {

    @Autowired
    private lateinit var webTestClient: WebTestClient

    @Autowired
    private lateinit var googleProvider: RecordingNewsProviderPort

    @BeforeEach
    fun resetProvider() {
        // 호출 기록 초기화(테스트끼리 공유하는 슬라이스 컨텍스트)
        googleProvider.lastKeyword = null
        googleProvider.articles = emptyList()
        googleProvider.failure = null
    }

    @Test
    @DisplayName("뉴스 provider를 실제 호출하고 샘플 응답을 반환한다")
    fun checkNewsProvider() {
        googleProvider.articles = listOf(
            article("NVIDIA 실적 발표", "https://kachi.com/news/1"),
            article("NVIDIA 신제품 공개", "https://kachi.com/news/2")
        )

        val json = exchange(source = "google", keyword = " NVIDIA ", expectedStatus = HttpStatus.OK)

        assertEquals(CollectedKeyword.of("NVIDIA"), googleProvider.lastKeyword)
        assertTrue(json.get("success").asBoolean())

        val data = json.get("data")
        assertEquals("GOOGLE", data.get("source").asString())
        assertEquals("NVIDIA", data.get("keyword").asString())
        assertEquals(2, data.get("fetchedCount").asInt())
        assertEquals("NVIDIA 실적 발표", data.get("samples").get(0).get("title").asString())
    }

    @Test
    @DisplayName("지원하지 않는 source이면 400 응답을 반환한다")
    fun returnBadRequestWhenSourceIsInvalid() {
        val json = exchange(source = "unknown", keyword = "NVIDIA", expectedStatus = ErrorCode.INVALID_NEWS_SOURCE.status)

        assertEquals(false, json.get("success").asBoolean())
        assertEquals(ErrorCode.INVALID_NEWS_SOURCE.name, json.get("error").get("code").asString())
    }

    @Test
    @DisplayName("source는 유효하지만 활성화된 provider가 없으면 404 응답을 반환한다")
    fun returnNotFoundWhenProviderIsNotEnabled() {
        val json = exchange(source = "NAVER", keyword = "NVIDIA", expectedStatus = ErrorCode.NEWS_PROVIDER_NOT_ENABLED.status)

        assertEquals(false, json.get("success").asBoolean())
        assertEquals(ErrorCode.NEWS_PROVIDER_NOT_ENABLED.name, json.get("error").get("code").asString())
    }

    @ParameterizedTest
    @EnumSource(NewsProviderErrorCode::class)
    @DisplayName("provider 호출이 실패하면 실패 코드와 상세를 실어 502 응답을 반환한다")
    fun returnBadGatewayWhenProviderFails(errorCode: NewsProviderErrorCode) {
        googleProvider.failure = NewsProviderException(
            source = NewsSource.GOOGLE,
            errorCode = errorCode,
            detail = FAILURE_DETAIL
        )

        val json = exchange(source = "GOOGLE", keyword = "NVIDIA", expectedStatus = ErrorCode.NEWS_PROVIDER_CALL_FAILED.status)

        assertEquals(false, json.get("success").asBoolean())
        assertEquals(ErrorCode.NEWS_PROVIDER_CALL_FAILED.name, json.get("error").get("code").asString())

        val message = json.get("error").get("message").asString()
        assertTrue(message.startsWith(errorCode.code), message)
        assertTrue(message.endsWith(FAILURE_DETAIL), message)
    }

    private fun exchange(source: String, keyword: String, expectedStatus: HttpStatus): JsonNode {
        val body = webTestClient.get()
            .uri("${ApiPaths.V1_ADMIN_NEWS_PROVIDER_HEALTH}?keyword={keyword}", source, keyword)
            .exchange()
            .expectStatus().isEqualTo(expectedStatus)
            .expectBody(String::class.java)
            .returnResult()
            .responseBody

        return JsonBody.parse(body)
    }

    private fun article(title: String, url: String): CollectedArticle {
        return CollectedArticle(
            source = NewsSource.GOOGLE,
            title = title,
            excerpt = "$title 발췌문",
            url = url,
            language = "ko",
            publishedAt = CollectorTestFixture.NOW
        )
    }

    @TestConfiguration
    class TestBeans {

        @Bean
        fun googleNewsProviderPort() = RecordingNewsProviderPort(NewsSource.GOOGLE)
    }

    private companion object {
        const val FAILURE_DETAIL = "503 Service Unavailable from GET https://news.google.com/rss/search"
    }
}
