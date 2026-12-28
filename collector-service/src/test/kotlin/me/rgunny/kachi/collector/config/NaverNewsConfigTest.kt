package me.rgunny.kachi.collector.config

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
import reactor.core.publisher.Mono
import java.time.Duration
import java.util.concurrent.ConcurrentLinkedQueue
import kotlin.test.assertEquals
import kotlin.test.assertTrue

@DisplayName("NaverNewsConfig")
class NaverNewsConfigTest {

    private val interval = Duration.ofMillis(100)
    private val properties = NaverNewsProperties(
        enabled = true,
        baseUrl = "https://openapi.naver.com",
        newsSearchPath = "/v1/search/news.json",
        clientId = "client-id",
        clientSecret = "client-secret",
        display = 100,
        start = 1,
        sort = "date",
        requestInterval = interval,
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
        @DisplayName("동시에 부른 요청을 간격마다 하나까지만 보낸다")
        fun limitRequestRate() = runBlocking {
            val exchange = RecordingExchangeFunction()
            val webClient = NaverNewsConfig().naverNewsWebClient(properties).mutate()
                .exchangeFunction(exchange)
                .build()

            List(REQUESTS) { async { webClient.get().uri("/").retrieve().toBodilessEntity().awaitSingle() } }
                .awaitAll()

            val sentAt = exchange.sentAt.sorted()
            assertEquals(REQUESTS, sentAt.size)
            // 첫 요청과 마지막 요청 사이에 드는 온전한 간격의 수 (첫 간격은 중간에서 시작할 수 있음)
            assertTrue(Duration.ofNanos(sentAt.last() - sentAt.first()) >= interval.multipliedBy(REQUESTS - 2L))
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

    /**
     * 요청을 보낸 시각을 모으고 200을 돌려주는 ExchangeFunction.
     */
    private class RecordingExchangeFunction : ExchangeFunction {

        val sentAt = ConcurrentLinkedQueue<Long>()

        override fun exchange(request: ClientRequest): Mono<ClientResponse> {
            sentAt += System.nanoTime()

            return Mono.just(ClientResponse.create(HttpStatus.OK).build())
        }
    }

    private companion object {
        const val REQUESTS = 6
    }
}
