package me.rgunny.kachi.collector.adapter.outbound.news.naver

import io.github.resilience4j.ratelimiter.RateLimiter
import io.github.resilience4j.ratelimiter.RateLimiterConfig
import io.github.resilience4j.reactor.ratelimiter.operator.RateLimiterOperator
import org.springframework.web.reactive.function.client.ClientRequest
import org.springframework.web.reactive.function.client.ClientResponse
import org.springframework.web.reactive.function.client.ExchangeFilterFunction
import org.springframework.web.reactive.function.client.ExchangeFunction
import reactor.core.publisher.Mono
import java.time.Duration

/**
 * Naver 요청을 [interval]마다 하나까지만 보내는 WebClient filter.
 *
 * Naver는 초당 한도를 application 단위로 세므로 Naver를 부르는 WebClient는 이 filter 하나를 함께 쓴다.
 */
class NaverRequestRateFilter(interval: Duration) : ExchangeFilterFunction {

    private val rateLimiter = RateLimiter.of(
        "naver-search",
        RateLimiterConfig.custom()
            .limitForPeriod(1)
            .limitRefreshPeriod(interval)
            .timeoutDuration(MAX_WAIT)
            .build()
    )

    override fun filter(request: ClientRequest, next: ExchangeFunction): Mono<ClientResponse> {
        return Mono.defer { next.exchange(request) }
            .transformDeferred(RateLimiterOperator.of(rateLimiter))
    }

    private companion object {
        // 차례를 기다리는 상한 (수집과 상태 확인이 겹쳐도 몇 건만 기다림)
        val MAX_WAIT: Duration = Duration.ofSeconds(5)
    }
}
