package me.rgunny.kachi.collector.config

import io.github.resilience4j.ratelimiter.RequestNotPermitted
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.reactor.awaitSingle
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Nested
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertDoesNotThrow
import org.junit.jupiter.api.assertThrows
import org.springframework.http.HttpStatus
import org.springframework.web.reactive.function.client.ClientRequest
import org.springframework.web.reactive.function.client.ClientResponse
import org.springframework.web.reactive.function.client.ExchangeFunction
import org.springframework.web.reactive.function.client.WebClient
import reactor.core.publisher.Mono
import java.time.Duration
import java.util.concurrent.atomic.AtomicInteger
import kotlin.test.assertEquals

@DisplayName("NaverNewsConfig")
class NaverNewsConfigTest {

    private val properties = NaverNewsProperties(
        enabled = true,
        baseUrl = "https://openapi.naver.com",
        newsSearchPath = "/v1/search/news.json",
        clientId = "client-id",
        clientSecret = "client-secret",
        display = 100,
        start = 1,
        sort = "date",
        requestInterval = Duration.ofMillis(100),
        connectTimeout = Duration.ofSeconds(2),
        responseTimeout = Duration.ofSeconds(5),
        readTimeout = Duration.ofSeconds(5),
        writeTimeout = Duration.ofSeconds(5),
        maxInMemorySize = 512 * 1024,
        excludedPressCodes = emptyList(),
    )

    @Nested
    @DisplayName("naverNewsWebClient()")
    inner class NaverNewsWebClient {

        @Test
        @DisplayName("한 간격에 둘째 요청은 보내지 않는다")
        fun limitRequestRate() {
            val exchange = CountingExchangeFunction()
            val webClient = webClientOf(exchange, requestInterval = Duration.ofHours(1))
            webClient.get().uri("/").retrieve().toBodilessEntity().block()

            assertThrows<RequestNotPermitted> {
                webClient.get().uri("/").retrieve().toBodilessEntity().block()
            }
            assertEquals(1, exchange.count.get())
        }

        @Test
        @DisplayName("동시에 부른 요청은 차례를 기다려 모두 보낸다")
        fun waitForTurn() = runBlocking {
            val exchange = CountingExchangeFunction()
            val webClient = webClientOf(exchange, requestInterval = properties.requestInterval)

            List(REQUESTS) { async { webClient.get().uri("/").retrieve().toBodilessEntity().awaitSingle() } }
                .awaitAll()

            assertEquals(REQUESTS, exchange.count.get())
        }

        @Test
        @DisplayName("요청 간격이 0이면 만들지 못한다")
        fun rejectZeroRequestInterval() {
            assertThrows<IllegalArgumentException> {
                NaverNewsConfig().naverNewsWebClient(properties.copy(requestInterval = Duration.ZERO))
            }
        }

        @Test
        @DisplayName("제외 언론사 코드는 숫자 3자리여야 한다")
        fun rejectMalformedPressCodes() {
            listOf("77", "0077", "07a").forEach { code ->
                assertThrows<IllegalArgumentException> {
                    NaverNewsConfig().naverNewsWebClient(properties.copy(excludedPressCodes = listOf("077", code)))
                }
            }
        }

        @Test
        @DisplayName("빈 목록과 숫자 3자리 코드 목록을 받는다")
        fun acceptEmptyAndWellFormedPressCodes() {
            listOf(emptyList(), listOf("077", "091")).forEach { codes ->
                assertDoesNotThrow { NaverNewsConfig().naverNewsWebClient(properties.copy(excludedPressCodes = codes)) }
            }
        }
    }

    private fun webClientOf(exchange: ExchangeFunction, requestInterval: Duration): WebClient {
        return NaverNewsConfig().naverNewsWebClient(properties.copy(requestInterval = requestInterval)).mutate()
            .exchangeFunction(exchange)
            .build()
    }

    /**
     * 보낸 요청 수를 세고 200을 돌려주는 ExchangeFunction.
     */
    private class CountingExchangeFunction : ExchangeFunction {

        val count = AtomicInteger()

        override fun exchange(request: ClientRequest): Mono<ClientResponse> {
            count.incrementAndGet()

            return Mono.just(ClientResponse.create(HttpStatus.OK).build())
        }
    }

    private companion object {
        const val REQUESTS = 6
    }
}
